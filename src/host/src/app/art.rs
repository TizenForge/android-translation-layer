// Starts ART (art-standalone) inside the signed process. The ART
// libraries and their glibc dependencies come from the data folder through the ELF loader.
use super::{Ptr, cstring, items, join, loader};
use crate::log_process;
use serde_json::Value;
use std::ffi::CString;
use std::ffi::{c_char, c_int};
use std::os::fd::{AsRawFd, OwnedFd};
use std::path::Path;
use std::ptr;
use std::time::Instant;

const JNI_VERSION_1_6: c_int = 0x0001_0006;
const STACK_SIZE: usize = 16 << 20;
const LOG_LIMIT: u64 = 4 << 20;
// Below this free space, for example on Tizen 3 with 60 MB, the logs of a few apps can fill the disk.
const LOW_DISK: u64 = 200 << 20;
const LOW_DISK_LOG_LIMIT: u64 = 1 << 20;
const FIND_CLASS: usize = 6;
const EXCEPTION_DESCRIBE: usize = 16;
const GET_STATIC_METHOD_ID: usize = 113;
const CALL_STATIC_OBJECT_METHOD_A: usize = 116;
const CALL_STATIC_VOID_METHOD_A: usize = 143;
const NEW_STRING_UTF: usize = 167;
const NEW_OBJECT_ARRAY: usize = 172;
const SET_OBJECT_ARRAY_ELEMENT: usize = 174;
const EXCEPTION_CHECK: usize = 228;
const DESTROY_JAVA_VM: usize = 3;
const DETACH_CURRENT_THREAD: usize = 5;
// An installed APK has no options of its own. With -Xint, ART also ignores the compiled code of the framework.
const DEFAULT_OPTIONS: [&str; 4] = ["-Xusejit:true", "-Xnoimage-dex2oat", "-Xmx256m", "-Xuse-stderr-logger"];
// The default period of 40 s loses the profile of a short run.
pub const PROFILE_OPTIONS: [&str; 2] = ["-Xjitsaveprofilinginfo", "-Xps-min-save-period-ms:20000"];
const LIBRARY_DIRS: [&str; 3] = ["lib/art", "lib/java/dex/art/natives", "lib"];

#[repr(C)]
struct JavaVmOption {
    string: *const c_char,
    extra: Ptr,
}

#[repr(C)]
pub struct JavaVmInitArgs {
    version: c_int,
    count: c_int,
    options: *const JavaVmOption,
    ignore_unrecognized: u8,
}

pub unsafe fn jni<T: Copy>(env: Env, index: usize) -> T {
    unsafe {
        let table = *env;
        *(table.add(index) as *const T)
    }
}

pub type Env = *mut *const usize;
pub type CreateJavaVm = unsafe extern "C" fn(*mut Ptr, *mut Env, *mut JavaVmInitArgs) -> c_int;

// Loads libart.so and its dependencies from the data folder, and gives the ART options
// of the session with the class path appended.
pub fn load(data_dir: &str, session: &Value, class_path: &str) -> Result<(CreateJavaVm, Vec<CString>), String> {
    let root = art_root(data_dir, session);
    let android_data = join(data_dir, "art-data");
    for dir in [&android_data, &join(&android_data, "dalvik-cache")] {
        let _ = std::fs::create_dir(dir);
    }
    set_env("ANDROID_DATA", &android_data);

    open_log(&join(data_dir, "art.log"));

    for dir in LIBRARY_DIRS {
        loader::add_search_dir(&join(&root, dir));
    }
    let start = Instant::now();
    loader::global_library("libsigchain.so")?;
    let art = loader::global_library("libart.so")?;
    log!("art: libraries loaded in {} ms", start.elapsed().as_millis());
    let create = loader::symbol(art, "JNI_CreateJavaVM").ok_or("libart.so has no JNI_CreateJavaVM")?;

    let mut options: Vec<CString> = match items(&session["options"]) {
        [] => DEFAULT_OPTIONS.iter().map(|o| cstring(o)).collect(),
        list => list.iter().filter_map(Value::as_str).map(cstring).collect(),
    };
    // The odex files come from the build. A dex2oat at the start cannot write to the package and only costs time.
    options.push(cstring("-Xnodex2oat"));
    options.push(cstring(&format!("-Djava.class.path={class_path}")));
    Ok((unsafe { std::mem::transmute::<usize, CreateJavaVm>(create) }, options))
}

fn art_root(data_dir: &str, session: &Value) -> String {
    join(data_dir, session["art_root"].as_str().unwrap_or("art"))
}

/// The start of dex2oat with the options of the build. The files of `shared/res` have no exec bit, and the interpreter
/// in dex2oat is the one of the build, so the loader of the TV starts it.
pub fn dex2oat(data_dir: &str, session: &Value) -> std::io::Result<Vec<String>> {
    let root = art_root(data_dir, session);
    let options = std::fs::read_to_string(join(&root, "dex2oat-options"))?;
    let libraries = LIBRARY_DIRS.map(|dir| join(&root, dir)).join(":");
    let start = ["/lib/ld-linux.so.3", "--library-path", &libraries, &join(&root, "bin/dex2oat")].map(String::from);
    Ok(start.into_iter().chain(options.lines().map(String::from)).collect())
}

fn open_log(path: &str) {
    tizenforge_app::logger::keep_previous(path.as_ref());
    if low_disk(path) {
        remove_old_logs(path);
    }
    let Ok(file) = std::fs::File::create(path) else { return };
    let file = OwnedFd::from(file);
    let copy = file.try_clone();
    let log = copy.and_then(log_process::spawn).unwrap_or(file);
    for fd in [1, 2] {
        unsafe { libc::dup2(log.as_raw_fd(), fd) };
    }
}

fn low_disk(path: &str) -> bool {
    let folder = Path::new(path).parent().unwrap_or(Path::new("/"));
    crate::odex::free_space(folder).is_ok_and(|free| free < LOW_DISK)
}

// Keeps the parts .1 and .2.
fn remove_old_logs(path: &str) {
    for part in 3..=5 {
        let _ = std::fs::remove_file(format!("{path}.{part}"));
    }
}

// An app that logs in a loop must not fill the TV disk, so the log keeps at most six parts of 4 MiB, or three parts of 1 MiB
// on a disk with little free space.
pub fn rotate_log(data_dir: &str) {
    let path = join(data_dir, "art.log");
    let size = std::fs::metadata(&path).map_or(0, |m| m.len());
    if size > LOG_LIMIT || (size > LOW_DISK_LOG_LIMIT && low_disk(&path)) {
        open_log(&path);
    }
}

// ART wants a large stack with a guard page, which the .NET thread may not have.
pub fn on_large_stack<F: FnOnce()>(f: F) -> Result<(), String> {
    extern "C" fn trampoline<F: FnOnce()>(arg: Ptr) -> Ptr {
        let f = unsafe { &mut *(arg as *mut Option<F>) };
        if let Some(f) = f.take() {
            f();
        }
        ptr::null_mut()
    }
    let mut f = Some(f);
    unsafe {
        let mut attr: libc::pthread_attr_t = std::mem::zeroed();
        libc::pthread_attr_init(&mut attr);
        libc::pthread_attr_setstacksize(&mut attr, STACK_SIZE);
        let mut thread: libc::pthread_t = 0;
        let created = libc::pthread_create(&mut thread, &attr, trampoline::<F>, (&mut f as *mut Option<F>).cast());
        libc::pthread_attr_destroy(&mut attr);
        if created != 0 {
            return Err(String::from("art: pthread_create failed"));
        }
        libc::pthread_join(thread, ptr::null_mut());
    }
    Ok(())
}

/// The exit waits this long for a TV player that still closes.
pub const PLAYER_CLOSE_LIMIT: std::time::Duration = std::time::Duration::from_secs(1);

// As an Android app process, System.exit runs the Java shutdown hooks and then ends without the libc exit handlers.
unsafe extern "C" fn exit_hook(status: c_int) {
    unsafe {
        log!("art: VM exiting with result code {status}, cleanup skipped");
        crate::player::wait_closed(PLAYER_CLOSE_LIMIT);
        release_screensaver();
        libc::fflush(ptr::null_mut());
        libc::_exit(status)
    }
}

// The exit paths of the app skip the drop of the screensaver::Hold of a window that keeps the screen on.
/// Also runs when the app calls `exit` itself, as Kodi does after a terminate.
pub unsafe extern "C" fn at_exit(status: c_int, _arg: Ptr) {
    release_screensaver();
    // The same line as tizenforge-app, because tools read the exit code from it.
    log!("app: exit code {status}");
    log::logger().flush();
}

fn release_screensaver() {
    if tizenforge_window::screensaver::release() {
        log!("art: screensaver override reset at exit");
    }
}

pub unsafe fn create_vm(create: CreateJavaVm, options: &[CString]) -> Result<(Ptr, Env), String> {
    unsafe {
        let mut list: Vec<JavaVmOption> = options.iter().map(|o| JavaVmOption { string: o.as_ptr(), extra: ptr::null_mut() }).collect();
        list.push(JavaVmOption { string: c"exit".as_ptr().cast(), extra: exit_hook as *const () as Ptr });
        for option in options {
            log!("art: option {}", option.to_str().unwrap_or("?"));
        }
        let mut args =
            JavaVmInitArgs { version: JNI_VERSION_1_6, count: list.len() as c_int, options: list.as_ptr(), ignore_unrecognized: 1 };
        let mut vm: Ptr = ptr::null_mut();
        let mut env: Env = ptr::null_mut();
        let start = Instant::now();
        let status = create(&mut vm, &mut env, &mut args);
        if status != 0 || env.is_null() {
            return Err(format!("art: JNI_CreateJavaVM returned {status}"));
        }
        log!("art: JNI_CreateJavaVM in {} ms", start.elapsed().as_millis());
        Ok((vm, env))
    }
}

pub unsafe fn detach(vm: Ptr) {
    unsafe {
        let detach: unsafe extern "C" fn(Ptr) -> c_int = jni(vm.cast(), DETACH_CURRENT_THREAD);
        detach(vm);
    }
}

// DestroyJavaVM waits for the threads that are not daemons. If one of them does not end,
// the watchdog stops the process after the limit.
pub unsafe fn destroy(vm: Ptr, status: c_int, limit: std::time::Duration) -> bool {
    unsafe {
        std::thread::spawn(move || {
            std::thread::sleep(limit);
            log!("art: the shutdown is longer than {} ms, exit", limit.as_millis());
            libc::_exit(status)
        });
        let start = Instant::now();
        detach(vm);
        let destroy: unsafe extern "C" fn(Ptr) -> c_int = jni(vm.cast(), DESTROY_JAVA_VM);
        let code = destroy(vm);
        log!("art: DestroyJavaVM returned {code} after {} ms", start.elapsed().as_millis());
        code == 0
    }
}

pub fn set_env(name: &str, value: &str) {
    unsafe { libc::setenv(cstring(name).as_ptr(), cstring(value).as_ptr(), 1) };
}

// libcore takes the default zone only from TimezoneGetter or /etc/timezone, and the TV has neither.
// ART starts its profile saver only for an app that registers its code paths.
pub unsafe fn register_profile(env: Env, profile: &str, class_path: &str) {
    unsafe {
        // The profile saver writes only to a file that exists.
        if let Err(e) = std::fs::OpenOptions::new().create(true).append(true).open(profile) {
            log!("art: cannot create {profile}: {e}");
        }
        let find_class: unsafe extern "C" fn(Env, *const c_char) -> Ptr = jni(env, FIND_CLASS);
        let get_static_method: unsafe extern "C" fn(Env, Ptr, *const c_char, *const c_char) -> Ptr = jni(env, GET_STATIC_METHOD_ID);
        let new_string: unsafe extern "C" fn(Env, *const c_char) -> Ptr = jni(env, NEW_STRING_UTF);
        let new_array: unsafe extern "C" fn(Env, c_int, Ptr, Ptr) -> Ptr = jni(env, NEW_OBJECT_ARRAY);
        let set_element: unsafe extern "C" fn(Env, Ptr, c_int, Ptr) = jni(env, SET_OBJECT_ARRAY_ELEMENT);
        let call_void: unsafe extern "C" fn(Env, Ptr, Ptr, *const u64) = jni(env, CALL_STATIC_VOID_METHOD_A);
        let exception_check: unsafe extern "C" fn(Env) -> u8 = jni(env, EXCEPTION_CHECK);
        let exception_describe: unsafe extern "C" fn(Env) = jni(env, EXCEPTION_DESCRIBE);
        let runtime = find_class(env, c"dalvik/system/VMRuntime".as_ptr());
        let string = find_class(env, c"java/lang/String".as_ptr());
        let register = get_static_method(env, runtime, c"registerAppInfo".as_ptr(), c"(Ljava/lang/String;[Ljava/lang/String;)V".as_ptr());
        if !register.is_null() && !string.is_null() {
            let profile = cstring(profile);
            let files: Vec<_> = class_path.split(':').map(cstring).collect();
            let paths = new_array(env, files.len() as c_int, string, ptr::null_mut());
            for (index, file) in files.iter().enumerate() {
                set_element(env, paths, index as c_int, new_string(env, file.as_ptr()));
            }
            let args = [new_string(env, profile.as_ptr()) as usize as u64, paths as usize as u64];
            call_void(env, runtime, register, args.as_ptr());
        }
        if exception_check(env) != 0 {
            exception_describe(env);
            log!("art: VMRuntime.registerAppInfo failed");
        }
    }
}

pub unsafe fn set_default_time_zone(env: Env, zone: &str) {
    unsafe {
        let find_class: unsafe extern "C" fn(Env, *const c_char) -> Ptr = jni(env, FIND_CLASS);
        let get_static_method: unsafe extern "C" fn(Env, Ptr, *const c_char, *const c_char) -> Ptr = jni(env, GET_STATIC_METHOD_ID);
        let new_string: unsafe extern "C" fn(Env, *const c_char) -> Ptr = jni(env, NEW_STRING_UTF);
        let call_object: unsafe extern "C" fn(Env, Ptr, Ptr, *const u64) -> Ptr = jni(env, CALL_STATIC_OBJECT_METHOD_A);
        let call_void: unsafe extern "C" fn(Env, Ptr, Ptr, *const u64) = jni(env, CALL_STATIC_VOID_METHOD_A);
        let exception_check: unsafe extern "C" fn(Env) -> u8 = jni(env, EXCEPTION_CHECK);
        let exception_describe: unsafe extern "C" fn(Env) = jni(env, EXCEPTION_DESCRIBE);
        let class = find_class(env, c"java/util/TimeZone".as_ptr());
        let get = get_static_method(env, class, c"getTimeZone".as_ptr(), c"(Ljava/lang/String;)Ljava/util/TimeZone;".as_ptr());
        let set = get_static_method(env, class, c"setDefault".as_ptr(), c"(Ljava/util/TimeZone;)V".as_ptr());
        if !get.is_null() && !set.is_null() {
            let name = cstring(zone);
            let id = new_string(env, name.as_ptr()) as usize as u64;
            let tz = call_object(env, class, get, &id) as usize as u64;
            call_void(env, class, set, &tz);
        }
        if exception_check(env) != 0 {
            exception_describe(env);
            log!("art: TimeZone.setDefault({zone}) failed");
        }
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn remove_old_logs_keeps_the_newest_parts() {
        let dir = std::env::temp_dir().join(format!("atl-logs-{}", std::process::id()));
        std::fs::create_dir_all(&dir).unwrap();
        let path = dir.join("art.log");
        for name in ["art.log", "art.log.1", "art.log.2", "art.log.3", "art.log.5", "other.log.3"] {
            std::fs::write(dir.join(name), "x").unwrap();
        }
        remove_old_logs(path.to_str().unwrap());
        let mut left: Vec<_> = std::fs::read_dir(&dir).unwrap().map(|e| e.unwrap().file_name().into_string().unwrap()).collect();
        left.sort();
        assert_eq!(left, ["art.log", "art.log.1", "art.log.2", "other.log.3"]);
        std::fs::remove_dir_all(&dir).unwrap();
    }
}
