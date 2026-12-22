//! The installed apps of the TV for launchers, and the role of this app as the Home app. The desktop build reads the apps
//! from the file that `ATLTV_APPS` names.

use std::ffi::{c_char, c_int};
use std::os::unix::fs::MetadataExt;

use crate::backend::{backend, c_text, log, text_of};
use crate::system::copy_text;

/// The extra data of an AppControl that holds the intent of another ATL app, as a text of `Intent.toUri`.
pub const INTENT: &str = "atltv_intent";

const SCREEN_SAVER: &str = "com.samsung.tv.glscreensaver-launcher";

/// The entry that makes this app the Home app. The end of the entry is a removal, so it must not have the ID of this app.
const OWN_HOME: &str = "io.github.tizenforge.atl.home";

#[cfg(target_arch = "arm")]
mod tv {
    use std::sync::Mutex;
    use std::sync::atomic::{AtomicBool, Ordering};
    use std::sync::mpsc::{Sender, channel};
    use std::time::Duration;

    use tizenforge_app::{AppControl, Event};
    use tizenforge_packages::{ApplicationInfo, ApplicationManager, HomeApp, PackageEvent, PackageEventState, PackageManager};
    use tizenforge_system::AvOutput;
    use tizenforge_system_client::{Home, Install, InstallRequest, Response, SystemClient};
    use tizenforge_window::screensaver;

    use super::message;
    use crate::backend::{lock, log};

    static RAISED: AtomicBool = AtomicBool::new(false);
    /// The page of the System package is open, and the user can change the Home app there.
    static PAGE_OPEN: AtomicBool = AtomicBool::new(false);

    static WATCHED: Mutex<bool> = Mutex::new(false);
    static SYSTEM: Mutex<Option<System>> = Mutex::new(None);
    /// The Home app that the System service reported. The data folder of Startup is private, so only the service knows its choice.
    static CHOSEN: Mutex<Option<String>> = Mutex::new(None);
    const TIMEOUT: Duration = Duration::from_secs(20);
    /// The System service asks the user for 60 s at most, and then a change takes 15 s at most.
    const HOME_TIMEOUT: Duration = Duration::from_secs(85);

    struct System {
        client: SystemClient,
        pending: Option<(u64, Home)>,
        install: Option<(u64, Sender<Result<Install, String>>)>,
    }

    impl System {
        fn connect(system: &mut Option<System>) -> Result<&mut System, String> {
            if system.is_none() {
                let app = crate::speech::application().ok_or("there is no application")?;
                let client = SystemClient::new(app, "io.github.tizenforge.system").map_err(|e| e.to_string())?;
                *system = Some(System { client, pending: None, install: None });
            }
            system.as_mut().ok_or_else(|| String::from("there is no client"))
        }
    }

    /// Sends a request to the installer and waits for the answer, which comes on the main thread. An error is a code.
    pub fn ask_installer(request: &InstallRequest) -> Result<Install, String> {
        let (sender, receiver) = channel();
        {
            let mut system = lock(&SYSTEM);
            let unavailable = |e: String| {
                log!("installer: {e}");
                String::from("unavailable")
            };
            let system = System::connect(&mut system).map_err(unavailable)?;
            let id = system.client.install(request).map_err(|e| unavailable(e.to_string()))?;
            // A cancel does not take the place of a question that waits.
            if matches!(request, InstallRequest::Cancel { .. }) {
                return Err(String::new());
            }
            system.install = Some((id, sender));
        }
        receiver.recv_timeout(TIMEOUT).unwrap_or_else(|_| Err(String::from("unavailable")))
    }

    /// The package of an application.
    pub fn package_of(id: &str) -> Option<String> {
        ApplicationManager::installed_application(id).ok().flatten().map(|app| app.package_id)
    }

    fn line(app: &ApplicationInfo) -> Option<String> {
        // An update of a firmware app from Samsung is not a preloaded app.
        let firmware = app.is_preload || app.application_id.starts_with("com.samsung.");
        let label = if firmware { super::firmware_label(&app.application_id)? } else { &app.label };
        Some(super::line(&app.application_id, label, &app.icon_path.to_string_lossy(), firmware, &super::shared_apk(&app.package_id)))
    }

    pub fn installed(launcher: bool) -> Result<String, String> {
        let app = crate::speech::application().ok_or("there is no application")?;
        let own = app.package_id();
        let apps = ApplicationManager::installed_applications().map_err(|e| e.to_string())?;
        let other =
            |app: &&ApplicationInfo| (!app.is_no_display || super::firmware_label(&app.application_id).is_some()) && app.package_id != own;
        let mut text: String = apps.iter().filter(other).filter_map(line).collect();
        if launcher {
            text += &super::line(HomeApp::SAMSUNG, "Samsung Home", &icon_of(HomeApp::SAMSUNG), true, "");
            // Before the first answer of the System service, the Home app is not known.
            if current_home().is_some_and(|home| home != app.application_id()) {
                let own = apps.iter().find(|info| info.application_id == app.application_id());
                let label = own.map_or("Launcher", |own| &own.label);
                text += &super::line(super::OWN_HOME, &format!("{label} Home"), &icon_of(app.application_id()), true, "");
            }
        }
        Ok(text)
    }

    fn icon_of(id: &str) -> String {
        let icon = ApplicationManager::installed_application(id).ok().flatten().map(|app| app.icon_path);
        icon.filter(|path| path.is_file()).unwrap_or_default().to_string_lossy().into_owned()
    }

    pub fn launch(id: &str) -> Result<(), String> {
        match id {
            super::OWN_HOME => select_home(true),
            // Its window ignores the keys unless the compositor starts it.
            super::SCREEN_SAVER => screensaver::show().then_some(()).ok_or_else(|| String::from("no window for the screen saver")),
            _ => start(id),
        }
    }

    /// Opens the page of the System package that has the Home app. An older System has no page.
    pub fn open_home_page() -> bool {
        const PAGE: &str = "io.github.tizenforge.system.settings";
        if !matches!(ApplicationManager::installed_application(PAGE), Ok(Some(_))) {
            return false;
        }
        let opened = start(PAGE).inspect_err(|e| log!("apps: no Home page: {e}")).is_ok();
        PAGE_OPEN.store(opened, Ordering::Release);
        opened
    }

    fn start(id: &str) -> Result<(), String> {
        AppControl::new(id).send_launch_request().map_err(|e| e.to_string())
    }

    pub fn start_activity(id: &str, intent: &str) -> Result<(), String> {
        let mut control = AppControl::new(id);
        control.extra_data.add(super::INTENT, intent);
        // The launch screen of a normal start ends a caller that has no first frame yet.
        control.extra_data.add("__NO_LOADING_LAUNCH", "enable");
        control.send_launch_request().map_err(|e| e.to_string())
    }

    /// The intent of another ATL app, or `None` for a start by the user.
    pub fn intent_of(event: &Event) -> Option<&str> {
        match event {
            Event::AppControl(control) => control.extra_data.get(super::INTENT),
            _ => None,
        }
    }

    /// The app manager started the app again after `atltv_restart`.
    pub fn is_restart(event: &Event) -> bool {
        matches!(event, Event::AppControl(control) if control.extra_data.get(crate::restart::RESTART).is_some())
    }

    /// Asks the System service, because the TV does not let an app select the Home app.
    pub fn select_home(own: bool) -> Result<(), String> {
        let home = if own { Home::Launcher } else { Home::Samsung };
        let mut system = lock(&SYSTEM);
        let system = System::connect(&mut system)?;
        if system.pending.is_some() {
            return Err(String::from("a change is in progress"));
        }
        let id = system.client.set_default_home(home).map_err(|e| format!("the System service: {e}"))?;
        system.pending = Some((id, home));
        // The answer of the service and the start of Samsung Home take about two seconds.
        if home == Home::Samsung {
            message("Opening Samsung Home");
        }
        std::thread::spawn(move || {
            std::thread::sleep(HOME_TIMEOUT);
            if let Some(system) = lock(&SYSTEM).as_mut()
                && system.pending.take_if(|(pending, _)| *pending == id).is_some()
            {
                message("The System service did not change the Home app");
            }
        });
        Ok(())
    }

    /// The app module calls this on the main thread for each event. Gives true for an answer of the System service.
    pub fn on_system_event(event: &Event) -> bool {
        let home = {
            let mut system = lock(&SYSTEM);
            let Some(system) = system.as_mut() else { return false };
            if let Some((id, result)) = system.client.install_response(event)
                && let Some((_, sender)) = system.install.take_if(|(pending, _)| *pending == id)
            {
                // The thread that asked can be past its time limit.
                let _ = sender.send(result);
                return true;
            }
            let Some((id, response)) = system.client.response(event) else { return false };
            let before = match &response {
                Response::Home { application_id } => lock(&CHOSEN).replace(application_id.clone()),
                _ => None,
            };
            let Some((_, home)) = system.pending.take_if(|(pending, _)| *pending == id) else {
                // The entry of this app depends on the Home app.
                if before != *lock(&CHOSEN) {
                    super::changed();
                }
                return true;
            };
            match response {
                Response::Error(e) => Err(e),
                response => {
                    log!("apps: Home: {response:?}");
                    Ok(home)
                }
            }
        };
        match home {
            Ok(Home::Samsung) => {
                if let Err(e) = start(HomeApp::SAMSUNG) {
                    message(&format!("Samsung Home did not start: {e}"));
                }
            }
            Ok(Home::Launcher) => {
                set_visible(true);
                message("This launcher is the Home app now");
            }
            Err(e) => message(&format!("The Home app did not change: {e}")),
        }
        super::changed();
        true
    }

    pub fn watch() -> Result<(), String> {
        let mut watched = lock(&WATCHED);
        if !*watched {
            let app = crate::speech::application().ok_or("there is no application")?;
            // The watch stays until the process ends.
            std::mem::forget(PackageManager::watch(app).map_err(|e| e.to_string())?);
            *watched = true;
            ask_home();
        }
        Ok(())
    }

    fn ask_home() {
        if HomeApp::current().is_ok_and(|home| by_startup(&home)) {
            let mut system = lock(&SYSTEM);
            let asked = System::connect(&mut system).and_then(|system| system.client.default_home().map_err(|e| e.to_string()));
            if let Err(e) = asked {
                log!("apps: no choice of Startup: {e}");
            }
        }
    }

    /// TizenForge Startup stays the Home app of the TV and opens the Home app that the System service chose.
    fn by_startup(home: &str) -> bool {
        home.ends_with(".startup")
    }

    /// The Home app that the user sees.
    fn current_home() -> Option<String> {
        match HomeApp::current() {
            Ok(home) if by_startup(&home) => lock(&CHOSEN).clone(),
            Ok(home) => Some(home),
            Err(e) => {
                log!("apps: no Home app: {e}");
                None
            }
        }
    }

    pub fn is_home() -> bool {
        let own = crate::speech::application().map(|app| app.application_id());
        current_home().is_some_and(|home| own.is_some_and(|own| home == own))
    }

    /// The ID and the label of the Home app, and `1` while a change is open, with a tab between them.
    pub fn home_app() -> String {
        let changing = lock(&SYSTEM).as_ref().is_some_and(|system| system.pending.is_some());
        let id = current_home().unwrap_or_default();
        let label = ApplicationManager::installed_application(&id).ok().flatten().map(|app| app.label);
        format!("{id}\t{}\t{}", label.unwrap_or_default(), u8::from(changing))
    }

    /// The app module calls this on the main thread for `PackagesEvent::PackageChanged`.
    pub fn on_package_event(event: &PackageEvent) {
        if event.state == PackageEventState::Completed {
            log!("apps: {:?} of {}", event.event_type, event.package_id);
            super::changed();
        }
    }

    /// The TV keeps its Home picture mode until the Home app reports that it is not in front.
    pub fn set_visible(visible: bool) {
        if visible && PAGE_OPEN.swap(false, Ordering::AcqRel) {
            ask_home();
        }
        if is_home()
            && let Err(e) = AvOutput::set_home_shown(visible)
        {
            log!("apps: home shown {visible}: {e}");
        }
    }

    /// A launch of the own ID gives `on_launch`, which must not open the Home page this time.
    pub fn raise() -> Result<(), String> {
        let app = crate::speech::application().ok_or("there is no application")?;
        RAISED.store(true, Ordering::Release);
        start(app.application_id()).inspect_err(|_| RAISED.store(false, Ordering::Release))
    }

    /// The app module calls this on the main thread for a launch of the running app.
    pub fn on_launch() {
        if !RAISED.swap(false, Ordering::AcqRel) && is_home() {
            // SAFETY: the backend gives a table of valid functions.
            unsafe { (super::backend().home_requested)() };
        }
    }
}

#[cfg(target_arch = "arm")]
pub use tv::{ask_installer, intent_of, is_restart, on_launch, on_package_event, on_system_event, package_of, set_visible};
#[cfg(target_arch = "arm")]
use tv::{home_app, installed, is_home, launch, open_home_page, raise, select_home, start_activity, watch};

#[cfg(not(target_arch = "arm"))]
mod desktop {
    use std::sync::atomic::{AtomicBool, Ordering};

    static HOME: AtomicBool = AtomicBool::new(false);
    const SAMSUNG: &str = "com.samsung.tv.csfs";

    pub fn installed(launcher: bool) -> Result<String, String> {
        let text = match std::env::var_os("ATLTV_APPS") {
            Some(path) => std::fs::read_to_string(&path).map_err(|e| format!("{}: {e}", path.display()))?,
            None => String::new(),
        };
        let mut apps: String = text
            .lines()
            .filter_map(|line| {
                let mut fields = line.split('\t');
                let (id, label, icon) = (fields.next()?, fields.next()?, fields.next()?);
                let preload = fields.next() == Some("1");
                Some(super::line(id, label, icon, preload, fields.next().unwrap_or_default()))
            })
            .collect();
        // The apps that the installer of the desktop build made.
        for app in std::env::var_os("ATLTV_INSTALLED").and_then(|folder| std::fs::read_dir(folder).ok()).into_iter().flatten().flatten() {
            let (name, apk) = (app.file_name().to_string_lossy().into_owned(), app.path().join("base.apk"));
            if !name.starts_with('.') && apk.exists() {
                apps += &super::line(&name, &name, "", false, &apk.to_string_lossy());
            }
        }
        if launcher {
            apps += &super::line(SAMSUNG, "Samsung Home", "", true, "");
            if !is_home() {
                apps += &super::line(super::OWN_HOME, "Desktop Home", "", true, "");
            }
        }
        Ok(apps)
    }

    #[allow(clippy::unnecessary_wraps)]
    pub fn launch(id: &str) -> Result<(), String> {
        match id {
            super::OWN_HOME => return select_home(true),
            super::SCREEN_SAVER => super::message("The screen saver starts"),
            _ => {}
        }
        Ok(())
    }

    #[allow(clippy::unnecessary_wraps)]
    pub fn select_home(own: bool) -> Result<(), String> {
        HOME.store(own, Ordering::Release);
        super::message(if own { "This launcher is the Home app now" } else { "Samsung Home is the Home app now" });
        super::changed();
        Ok(())
    }

    /// The desktop build has no System package, so the tests see the page of ATL.
    pub fn open_home_page() -> bool {
        false
    }

    /// The test starts the other app.
    #[allow(clippy::unnecessary_wraps)]
    pub fn start_activity(_: &str, _: &str) -> Result<(), String> {
        Ok(())
    }

    #[allow(clippy::unnecessary_wraps)]
    pub fn watch() -> Result<(), String> {
        Ok(())
    }

    pub fn is_home() -> bool {
        HOME.load(Ordering::Acquire)
    }

    pub fn home_app() -> String {
        String::from(if is_home() { "io.github.tizenforge.atl.desktop\tDesktop\t0" } else { "com.samsung.tv.csfs\tSamsung Home\t0" })
    }

    #[allow(clippy::unnecessary_wraps)]
    pub fn raise() -> Result<(), String> {
        Ok(())
    }

    /// The desktop build gets no launch request.
    pub fn intent_of(_: &tizenforge_app::Event) -> Option<&str> {
        None
    }

    /// Simulates a change of the installed apps in the desktop build.
    #[unsafe(no_mangle)]
    extern "C" fn atltv_desktop_apps() {
        super::changed();
    }

    /// Makes this app the Home app and simulates the Home key in the desktop build.
    #[unsafe(no_mangle)]
    extern "C" fn atltv_desktop_home() {
        HOME.store(true, Ordering::Release);
        // SAFETY: the backend gives a table of valid functions.
        unsafe { (super::backend().home_requested)() };
    }
}
#[cfg(not(target_arch = "arm"))]
use desktop::{home_app, installed, is_home, launch, open_home_page, raise, select_home, start_activity, watch};

/// The signer certificate of a Tizen package as Base64 of its DER bytes: the author certificate, else the distributor certificate.
/// The first certificate of a signature file is the one that signed it.
#[cfg_attr(not(target_arch = "arm"), allow(dead_code))]
fn signer_of(folder: &std::path::Path) -> Option<String> {
    const START: &str = "<X509Certificate>";
    ["author-signature.xml", "signature1.xml"].iter().find_map(|name| {
        let xml = std::fs::read_to_string(folder.join(name)).ok()?;
        let start = xml.find(START)? + START.len();
        let end = start + xml[start..].find("</X509Certificate>")?;
        Some(xml[start..end].split_whitespace().collect())
    })
}

#[cfg(target_arch = "arm")]
fn signer(id: &str) -> Option<String> {
    let package = package_of(id)?;
    ["/opt/usr/apps", "/usr/apps"].iter().find_map(|root| signer_of(&std::path::Path::new(root).join(&package)))
}

#[cfg(not(target_arch = "arm"))]
fn signer(_: &str) -> Option<String> {
    None
}

/// Writes the signer certificate of the Tizen package of an app into `out` of `size` bytes like `atltv_installed_apps`. The
/// text is empty when the package has no signature.
///
/// # Safety
/// `id` is a C text, and `out` is NULL or has `size` writable bytes.
#[unsafe(no_mangle)]
unsafe extern "C" fn atltv_app_signer(id: *const c_char, out: *mut c_char, size: usize) -> usize {
    // SAFETY: the caller gives a C text.
    let id = unsafe { text_of(id) };
    // SAFETY: the caller gives the buffer.
    unsafe { copy_text(&signer(&id).unwrap_or_default(), out, size) }
}

/// Brings the window of this app in front of the other apps of the TV.
#[unsafe(no_mangle)]
extern "C" fn atltv_raise() -> bool {
    raise().inspect_err(|e| log!("apps: no raise: {e}")).is_ok()
}

/// Shows a text to the user.
pub fn message(text: &str) {
    log!("apps: {text}");
    // SAFETY: the backend gives a table of valid functions and copies the text.
    unsafe { (backend().message_shown)(c_text(text).as_ptr()) };
}

pub fn changed() {
    // SAFETY: the backend gives a table of valid functions.
    unsafe { (backend().apps_changed)() };
}

/// The firmware apps that a person can start, with their names. The package data does not separate them from the factory, hotel
/// and update pages, which are visible apps too. The settings and the live TV are hidden apps. The visible apps `com.samsung.tv.coba.setting`,
/// `.livetv` and `.source` have no program file.
#[cfg(target_arch = "arm")]
const FIRMWARE_APPS: [(&str, &str); 6] = [
    ("com.samsung.tv.store", "Apps"),
    ("com.samsung.tv.cobalt-yt", "YouTube"),
    ("com.samsung.tv.cobalt-ytkids", "YouTube Kids"),
    ("com.samsung.tv.remoteguide", "Remote Guide"),
    ("org.tizen.menu", "TV Settings"),
    ("org.tizen.tv-viewer", "Live TV"),
];

#[cfg(target_arch = "arm")]
fn firmware_label(id: &str) -> Option<&'static str> {
    FIRMWARE_APPS.iter().find(|app| app.0 == id).map(|app| app.1)
}

/// The APK of a wrapper, which other apps can read. Empty for another package.
#[cfg(target_arch = "arm")]
fn shared_apk(package: &str) -> String {
    let files = std::fs::read_dir(format!("/opt/usr/apps/{package}/shared/res/app")).into_iter().flatten().flatten();
    // The split APKs of the app are beside the base APK, and they have no components.
    let apk = files.map(|file| file.path()).find(|path| {
        path.extension().is_some_and(|extension| extension == "apk")
            && !path.file_name().is_some_and(|name| name.to_string_lossy().starts_with("split_"))
    });
    apk.map(|path| path.to_string_lossy().into_owned()).unwrap_or_default()
}

/// One app for `atltv_installed_apps`. An app without a label gets the last part of its ID. The last field changes with each
/// install of the APK.
fn line(id: &str, label: &str, icon: &str, preload: bool, apk: &str) -> String {
    let label = label.replace(['\t', '\n'], " ");
    let label = match label.trim() {
        "" => id.rsplit('.').next().unwrap_or(id),
        label => label,
    };
    let changed = std::fs::metadata(apk).map_or(0, |file| file.ctime() * 1_000_000_000 + file.ctime_nsec());
    format!("{id}\t{label}\t{icon}\t{}\t{apk}\t{changed}\n", c_int::from(preload))
}

/// Writes the apps that the user can start, and for a launcher the entries that change the Home app, into `out` of `size` bytes and gives the length of the whole text.
///
/// # Safety
/// `out` is NULL or has `size` writable bytes.
#[unsafe(no_mangle)]
unsafe extern "C" fn atltv_installed_apps(launcher: bool, out: *mut c_char, size: usize) -> usize {
    let apps = installed(launcher).unwrap_or_else(|e| {
        log!("apps: no installed apps: {e}");
        String::new()
    });
    // SAFETY: the caller gives the buffer.
    unsafe { copy_text(&apps, out, size) }
}

/// Starts a watch of the installed apps, which calls `apps_changed` of the backend.
#[unsafe(no_mangle)]
extern "C" fn atltv_watch_apps() -> bool {
    watch().inspect_err(|e| log!("apps: no watch: {e}")).is_ok()
}

/// # Safety
/// `id` is a C text.
#[unsafe(no_mangle)]
unsafe extern "C" fn atltv_launch_app(id: *const c_char) -> bool {
    // SAFETY: the caller gives a C text.
    let id = unsafe { text_of(id) };
    log!("apps: start {id}");
    launch(&id).inspect_err(|e| message(&format!("The TV did not start {id}: {e}"))).is_ok()
}

/// Opens the page of the System package that has the Home app. Gives false when the TV does not have this page.
#[unsafe(no_mangle)]
extern "C" fn atltv_open_home_page() -> bool {
    open_home_page()
}

/// Selects this app or Samsung Home as the Home app.
#[unsafe(no_mangle)]
extern "C" fn atltv_select_home(own: bool) -> bool {
    log!("apps: select {} as the Home app", if own { "this app" } else { "Samsung Home" });
    select_home(own).inspect_err(|e| message(&format!("The Home app did not change: {e}"))).is_ok()
}

/// Starts an activity in another ATL app.
///
/// # Safety
/// `id` and `intent` are C texts.
#[unsafe(no_mangle)]
unsafe extern "C" fn atltv_start_activity(id: *const c_char, intent: *const c_char) -> bool {
    // SAFETY: the caller gives C texts.
    let (id, intent) = unsafe { (text_of(id), text_of(intent)) };
    // The intent can hold a secret of the app, so the log has only the ID.
    log!("apps: start an activity of {id}");
    start_activity(&id, &intent).inspect_err(|e| log!("apps: no start of {id}: {e}")).is_ok()
}

/// Writes the ID and the label of the Home app and the mark of an open change into `out` of `size` bytes and gives the length of the whole text.
///
/// # Safety
/// `out` is NULL or has `size` writable bytes.
#[unsafe(no_mangle)]
unsafe extern "C" fn atltv_home_app(out: *mut c_char, size: usize) -> usize {
    // SAFETY: the caller gives the buffer.
    unsafe { copy_text(&home_app(), out, size) }
}

#[unsafe(no_mangle)]
extern "C" fn atltv_is_home() -> bool {
    is_home()
}

#[cfg(test)]
mod tests {
    use super::{line, signer_of};

    #[test]
    fn line_has_one_row_and_a_label() {
        assert_eq!(line("org.a", "My\tTV\nApp", "/i.png", true, ""), "org.a\tMy TV App\t/i.png\t1\t\t0\n");
        assert_eq!(line("org.example.player", " ", "", false, "/none"), "org.example.player\tplayer\t\t0\t/none\t0\n");
    }

    #[test]
    fn the_signer_is_the_first_author_certificate() {
        let folder = std::env::temp_dir().join(format!("atl-signer-{}", std::process::id()));
        std::fs::create_dir_all(&folder).unwrap();
        assert_eq!(signer_of(&folder), None);
        std::fs::write(folder.join("signature1.xml"), "<X509Certificate>RElTVA==</X509Certificate>").unwrap();
        assert_eq!(signer_of(&folder).as_deref(), Some("RElTVA=="));
        let author = "<KeyInfo><X509Data>\n<X509Certificate>QUFB\nQkJC\n</X509Certificate>\n<X509Certificate>Q0E=</X509Certificate>";
        std::fs::write(folder.join("author-signature.xml"), author).unwrap();
        assert_eq!(signer_of(&folder).as_deref(), Some("QUFBQkJC"));
        std::fs::remove_dir_all(&folder).unwrap();
    }
}
