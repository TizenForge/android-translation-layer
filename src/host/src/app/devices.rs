// The input devices of the TV for the backend. The key devices of the Wayland seat come from the platform as sysfs
// descriptions, because the app user cannot open their event nodes, and their keys come from wl_keyboard. The game
// pads come from the gamepad service of the TV, and each pad shows as an Xbox 360 pad, so that the Android key layout
// of that pad maps the buttons and axes of the service.
use super::errno;
use std::collections::HashMap;
use std::ffi::{CStr, CString, c_char, c_int};
use std::ptr;
use std::sync::atomic::{AtomicBool, Ordering};
use std::sync::{Arc, Mutex, PoisonError};
use std::thread::JoinHandle;
use std::time::{Duration, Instant};
use tizenforge_app::Application;
use tizenforge_gamepad::input::{self, AbsInfo, DeviceInfo, EV_ABS, EV_KEY, EV_SYN};
use tizenforge_gamepad::{GamepadService, GamepadServiceWatch, ServicePad};

const RESCAN_EVERY: Duration = Duration::from_secs(2);
const PAD_ID_BASE: c_int = 1000;
const PAD_IDLE: Duration = Duration::from_millis(10);
const PAD_RESCAN: Duration = Duration::from_secs(1);
const BUS_USB: u16 = 3;
const XBOX_360: (u16, u16) = (0x045e, 0x028e);
const KIND_BUTTON: i32 = 1;
const KIND_AXIS: i32 = 3;
// The service buttons and the evdev keys of the Android layout Vendor_045e_Product_028e.kl.
const PAD_KEYS: [(i32, u16); 11] =
    [(0, 304), (1, 305), (2, 307), (3, 308), (4, 310), (5, 311), (10, 317), (11, 318), (12, 314), (13, 315), (14, 316)];
// The service axes have the evdev codes. The ranges are those of the xpad driver, because the layout sets flat 4096.
const STICKS: [u16; 4] = [0, 1, 3, 4];
const TRIGGERS: [u16; 2] = [2, 5];
const HATS: [u16; 2] = [16, 17];
const STICK_RANGE: (i32, i32) = (-32768, 32767);
const TRIGGER_RANGE: (i32, i32) = (0, 1023);

// struct atltv_input_device of host.h.
#[repr(C)]
pub struct DeviceDesc {
    pub id: c_int,
    pub name: *const c_char,
    pub location: *const c_char,
    pub unique_id: *const c_char,
    pub bus: c_int,
    pub vendor: c_int,
    pub product: c_int,
    pub version: c_int,
    pub configuration: *const c_char,
    pub key_bits: [u8; 96],
    pub abs_bits: [u8; 8],
    pub rel_bits: [u8; 2],
    pub sw_bits: [u8; 3],
    pub led_bits: [u8; 2],
    pub ff_bits: [u8; 16],
    pub msc_bits: [u8; 1],
    pub prop_bits: [u8; 4],
    pub abs: [AbsInfo; 64],
}

pub struct Device {
    pub id: c_int,
    info: DeviceInfo,
    desc: Box<DeviceDesc>,
    strings: [CString; 4],
}

impl Device {
    fn new(id: c_int, info: DeviceInfo, configuration: Option<&str>) -> Device {
        let strings =
            [ffi_string(&info.name), ffi_string(&info.location), ffi_string(&info.unique_id), ffi_string(configuration.unwrap_or(""))];
        let desc = Box::new(DeviceDesc {
            id,
            name: strings[0].as_ptr(),
            location: strings[1].as_ptr(),
            unique_id: strings[2].as_ptr(),
            bus: info.bus as c_int,
            vendor: info.vendor as c_int,
            product: info.product as c_int,
            version: info.version as c_int,
            configuration: if configuration.is_some() { strings[3].as_ptr() } else { ptr::null() },
            key_bits: info.key_bits,
            abs_bits: info.abs_bits,
            rel_bits: info.rel_bits,
            sw_bits: info.sw_bits,
            led_bits: info.led_bits,
            ff_bits: info.ff_bits,
            msc_bits: info.msc_bits,
            prop_bits: info.property_bits,
            abs: info.abs,
        });
        Device { id, info, desc, strings }
    }

    // A key device of the seat. Its keys arrive through Wayland, so the description keeps only the key, LED, switch,
    // MSC and property bits, and the layout is the Tizen key layout of the seat.
    fn seat(mut info: DeviceInfo) -> Device {
        info.abs_bits = [0; 8];
        info.rel_bits = [0; 2];
        info.ff_bits = [0; 16];
        Device::new(info.node as c_int, info, Some("keyboard.layout = Tizen_Remote\n"))
    }

    pub fn desc(&self) -> &DeviceDesc {
        &self.desc
    }

    pub fn has_key(&self, code: u32) -> bool {
        u16::try_from(code).is_ok_and(|code| self.info.has_key(code))
    }

    fn name(&self) -> &CStr {
        &self.strings[0]
    }
}

fn ffi_string(text: &str) -> CString {
    CString::new(text.replace('\0', "")).unwrap_or_default()
}

/// The values of `android.hardware.BatteryState.STATUS_*`.
fn battery_status(text: &str) -> c_int {
    match text {
        "Charging" => 2,
        "Discharging" => 3,
        "Not charging" => 4,
        "Full" => 5,
        _ => 1,
    }
}

/// The battery that the HID driver of a device gives in `power_supply` of the device folder: its capacity in percent or -1, and its status.
fn battery_in(device: &std::path::Path) -> Option<(c_int, c_int)> {
    for entry in std::fs::read_dir(device.join("power_supply")).ok()?.flatten() {
        let read = |file: &str| std::fs::read_to_string(entry.path().join(file)).ok().map(|s| s.trim_end().to_string());
        if read("present").as_deref() == Some("0") {
            continue;
        }
        let capacity = read("capacity").and_then(|v| v.parse::<c_int>().ok()).map_or(-1, |v| v.clamp(0, 100));
        return Some((capacity, battery_status(read("status").as_deref().unwrap_or(""))));
    }
    None
}

/// The sysfs folder of the input device that has the name. The service does not tell the event node of a pad.
fn input_device_named(name: &str) -> Option<std::path::PathBuf> {
    std::fs::read_dir("/sys/class/input").ok()?.flatten().map(|entry| entry.path()).find(|path| {
        path.file_name().is_some_and(|n| n.to_string_lossy().starts_with("input"))
            && std::fs::read_to_string(path.join("name")).is_ok_and(|n| n.trim_end() == name)
    })
}

/// Writes the battery of the host device `id` and gives true, or gives false when the device has no battery.
///
/// # Safety
/// `capacity` and `status` are NULL or writable.
#[unsafe(no_mangle)]
unsafe extern "C" fn atltv_input_battery(id: c_int, capacity: *mut c_int, status: *mut c_int) -> bool {
    let folder = if id >= PAD_ID_BASE {
        let name = pad_names().iter().find(|(pad, _)| *pad == id).map(|(_, name)| name.clone());
        name.and_then(|name| input_device_named(&name)).map(|input| input.join("device"))
    } else {
        Some(std::path::PathBuf::from(format!("/sys/class/input/event{id}/device/device")))
    };
    let Some((level, state)) = folder.and_then(|folder| battery_in(&folder)) else {
        return false;
    };
    // SAFETY: the caller gives NULL or writable values.
    unsafe {
        if !capacity.is_null() {
            *capacity = level;
        }
        if !status.is_null() {
            *status = state;
        }
    }
    true
}

// The names of the pads by id, for the battery.
static PAD_NAMES: Mutex<Vec<(c_int, String)>> = Mutex::new(Vec::new());

fn pad_names() -> std::sync::MutexGuard<'static, Vec<(c_int, String)>> {
    PAD_NAMES.lock().unwrap_or_else(PoisonError::into_inner)
}

pub trait Sink {
    fn added(&mut self, device: &Device);
    fn removed(&mut self, id: c_int);
    fn event(&mut self, id: c_int, when_us: i64, kind: u16, code: u16, value: i32);
}

pub struct Devices {
    pub seat: Vec<Device>,
    pads: Option<Pads>,
    epoll: c_int,
    next_scan: Instant,
}

impl Devices {
    pub fn new(app: &Application, app_fd: c_int) -> Devices {
        let epoll = unsafe { libc::epoll_create1(libc::EPOLL_CLOEXEC) };
        let pads = Pads::new(app).inspect_err(|e| log!("input: no game pads: {e}")).ok();
        let devices = Devices { seat: Vec::new(), pads, epoll, next_scan: Instant::now() };
        devices.watch(app_fd);
        if let Some(pads) = &devices.pads {
            devices.watch(pads.wake);
        }
        devices
    }

    // The backend polls this descriptor: it becomes readable for the app events and the pads.
    pub fn fd(&self) -> c_int {
        self.epoll
    }

    pub fn watch(&self, fd: c_int) {
        let mut event = libc::epoll_event { events: libc::EPOLLIN as u32, u64: fd as u64 };
        if unsafe { libc::epoll_ctl(self.epoll, libc::EPOLL_CTL_ADD, fd, &mut event) } < 0 {
            log!("input: epoll add {fd} failed, errno {}", errno());
        }
    }

    pub fn scan(&mut self, sink: &mut dyn Sink) {
        let present: Vec<Device> = input::key_devices().into_iter().map(Device::seat).collect();
        self.seat.retain(|d| {
            let keep = present.iter().any(|p| p.info.node == d.info.node && p.name() == d.name());
            if !keep {
                log!("input: seat device event{} removed", d.info.node);
                sink.removed(d.id);
            }
            keep
        });
        for device in present {
            if !self.seat.iter().any(|d| d.info.node == device.info.node) {
                log!("input: seat device event{} {:?}", device.info.node, device.name());
                sink.added(&device);
                self.seat.push(device);
            }
        }
        self.seat.sort_by_key(|d| d.info.node);
        self.next_scan = Instant::now() + RESCAN_EVERY;
    }

    // The first seat device that has the key gets it, because wl_keyboard does not tell the device.
    pub fn seat_device_for(&self, key: u32) -> Option<c_int> {
        self.seat.iter().find(|d| d.has_key(key)).or(self.seat.first()).map(|d| d.id)
    }

    pub fn poll(&mut self, sink: &mut dyn Sink) {
        if Instant::now() >= self.next_scan {
            self.scan(sink);
        }
        let Some(pads) = &self.pads else { return };
        let mut count = 0u64;
        // SAFETY: the eventfd is open while the pads live, and the read clears it.
        unsafe { libc::read(pads.wake, (&raw mut count).cast(), 8) };
        let events = std::mem::take(&mut *pads.shared.events());
        for event in events {
            match event {
                PadEvent::Added(device) => {
                    log!("input: game pad {} {:?}", device.id - PAD_ID_BASE, device.name());
                    sink.added(&device);
                }
                PadEvent::Removed(id) => {
                    log!("input: game pad {} removed", id - PAD_ID_BASE);
                    sink.removed(id);
                }
                PadEvent::Input { id, kind, code, value } => sink.event(id, 0, kind, code, value),
            }
        }
    }

    // The service gives inputs only to the app that has the focus, and a pause ends the connections.
    pub fn set_pads_active(&self, active: bool) {
        if let Some(pads) = &self.pads {
            pads.shared.active.store(active, Ordering::Relaxed);
        }
    }

    pub fn pads_changed(&self) {
        if let Some(pads) = &self.pads {
            pads.shared.changed.store(true, Ordering::Relaxed);
        }
    }

    pub fn seat_key(&self, sink: &mut dyn Sink, id: c_int, code: u32, value: i32) {
        sink.event(id, 0, EV_KEY, code as u16, value);
        if value != 2 {
            sink.event(id, 0, EV_SYN, 0, 0);
        }
    }
}

impl Drop for Devices {
    fn drop(&mut self) {
        self.pads = None;
        unsafe { libc::close(self.epoll) };
    }
}

enum PadEvent {
    Added(Box<Device>),
    Removed(c_int),
    Input { id: c_int, kind: u16, code: u16, value: i32 },
}

// SAFETY: the pointers of a Device point into its own strings, which move with it.
unsafe impl Send for Device {}

struct Shared {
    events: Mutex<Vec<PadEvent>>,
    active: AtomicBool,
    changed: AtomicBool,
    stop: AtomicBool,
    wake: c_int,
}

impl Shared {
    fn events(&self) -> std::sync::MutexGuard<'_, Vec<PadEvent>> {
        self.events.lock().unwrap_or_else(PoisonError::into_inner)
    }

    fn send(&self, events: impl IntoIterator<Item = PadEvent>) {
        self.events().extend(events);
        let one = 1u64;
        // SAFETY: the eventfd is open while the thread runs.
        unsafe { libc::write(self.wake, (&raw const one).cast(), 8) };
    }
}

// Each call to the service waits for about 10 ms, so a thread reads the pads and wakes the loop through an eventfd.
struct Pads {
    shared: Arc<Shared>,
    wake: c_int,
    thread: Option<JoinHandle<()>>,
    _watch: GamepadServiceWatch,
}

impl Pads {
    fn new(app: &Application) -> Result<Pads, Box<dyn std::error::Error>> {
        let service = GamepadService::open()?;
        let watch = service.watch(app)?;
        let wake = unsafe { libc::eventfd(0, libc::EFD_NONBLOCK | libc::EFD_CLOEXEC) };
        if wake < 0 {
            return Err(format!("eventfd: errno {}", errno()).into());
        }
        let shared = Arc::new(Shared {
            events: Mutex::new(Vec::new()),
            active: AtomicBool::new(true),
            changed: AtomicBool::new(false),
            stop: AtomicBool::new(false),
            wake,
        });
        let thread = std::thread::Builder::new().name("gamepad".into()).spawn({
            let shared = shared.clone();
            move || read_pads(&service, &shared)
        });
        match thread {
            Ok(thread) => Ok(Pads { shared, wake, thread: Some(thread), _watch: watch }),
            Err(e) => {
                unsafe { libc::close(wake) };
                Err(e.into())
            }
        }
    }
}

impl Drop for Pads {
    fn drop(&mut self) {
        self.shared.stop.store(true, Ordering::Relaxed);
        if let Some(thread) = self.thread.take() {
            let _ = thread.join();
        }
        unsafe { libc::close(self.wake) };
    }
}

struct Pad {
    id: c_int,
    uid: String,
    // None while the app is paused: the pad stays in Android, and a resume connects it again.
    service: Option<ServicePad>,
    ranges: HashMap<u16, (i32, i32)>,
}

impl Pad {
    fn input(&self, kind: i32, code: i32, value: i32) -> Option<PadEvent> {
        let id = self.id;
        match kind {
            KIND_BUTTON => {
                let key = PAD_KEYS.iter().find(|(button, _)| *button == code)?.1;
                Some(PadEvent::Input { id, kind: EV_KEY, code: key, value: (value != 0).into() })
            }
            KIND_AXIS => {
                let code = u16::try_from(code).ok()?;
                let value = if HATS.contains(&code) {
                    value.signum()
                } else {
                    let to = if STICKS.contains(&code) {
                        STICK_RANGE
                    } else if TRIGGERS.contains(&code) {
                        TRIGGER_RANGE
                    } else {
                        return None;
                    };
                    rescale(value, self.ranges.get(&code).copied().unwrap_or(to), to)
                };
                Some(PadEvent::Input { id, kind: EV_ABS, code, value })
            }
            _ => None,
        }
    }

    // A pause can hide the release of a button, so the pad must not keep a held button or a tilted stick.
    fn released(&self) -> Vec<PadEvent> {
        let id = self.id;
        let keys = PAD_KEYS.iter().map(|&(_, code)| PadEvent::Input { id, kind: EV_KEY, code, value: 0 });
        let sticks = STICKS.iter().map(|&code| PadEvent::Input { id, kind: EV_ABS, code, value: 0 });
        let others = TRIGGERS.iter().chain(&HATS).map(|&code| PadEvent::Input { id, kind: EV_ABS, code, value: 0 });
        keys.chain(sticks).chain(others).chain([PadEvent::Input { id, kind: EV_SYN, code: 0, value: 0 }]).collect()
    }
}

fn rescale(value: i32, from: (i32, i32), to: (i32, i32)) -> i32 {
    let span = (from.1 as i64 - from.0 as i64).max(1);
    let scaled = (value as i64 - from.0 as i64) * (to.1 as i64 - to.0 as i64) / span + to.0 as i64;
    scaled.clamp(to.0 as i64, to.1 as i64) as i32
}

fn pad_info(slot: u8, name: &str, uid: &str) -> DeviceInfo {
    let mut info = DeviceInfo {
        node: slot,
        name: name.into(),
        location: String::new(),
        unique_id: uid.into(),
        bus: BUS_USB,
        vendor: XBOX_360.0,
        product: XBOX_360.1,
        version: 0,
        key_bits: [0; 96],
        abs_bits: [0; 8],
        rel_bits: [0; 2],
        sw_bits: [0; 3],
        led_bits: [0; 2],
        ff_bits: [0; 16],
        msc_bits: [0; 1],
        property_bits: [0; 4],
        abs: [AbsInfo::default(); 64],
    };
    for (_, key) in PAD_KEYS {
        info.key_bits[key as usize / 8] |= 1 << (key % 8);
    }
    let axes = STICKS.iter().map(|&a| (a, STICK_RANGE, 16, 128)).chain(TRIGGERS.iter().map(|&a| (a, TRIGGER_RANGE, 0, 0)));
    for (code, (minimum, maximum), fuzz, flat) in axes.chain(HATS.iter().map(|&a| (a, (-1, 1), 0, 0))) {
        info.abs_bits[code as usize / 8] |= 1 << (code % 8);
        info.abs[code as usize] = AbsInfo { value: 0, minimum, maximum, fuzz, flat, resolution: 0 };
    }
    info
}

fn read_pads(service: &GamepadService, shared: &Shared) {
    let mut pads: Vec<Pad> = Vec::new();
    let mut scanned: Option<Instant> = None;
    let mut paused = false;
    let mut failed = false;
    while !shared.stop.load(Ordering::Relaxed) {
        if !shared.active.load(Ordering::Relaxed) {
            if !std::mem::replace(&mut paused, true) {
                shared.send(pads.iter_mut().flat_map(|pad| {
                    pad.service = None;
                    pad.released()
                }));
            }
            std::thread::sleep(PAD_IDLE);
            continue;
        }
        if std::mem::take(&mut paused) {
            scanned = None;
        }
        let due = pads.iter().any(|pad| pad.service.is_none()) || pads.is_empty();
        if shared.changed.swap(false, Ordering::Relaxed) || (due && scanned.is_none_or(|at| at.elapsed() >= PAD_RESCAN)) {
            scanned = Some(Instant::now());
            if let Err(e) = scan_pads(service, shared, &mut pads) {
                log!("input: game pads: {e}");
            }
        }
        let start = Instant::now();
        let mut idle = true;
        for pad in &pads {
            let Some(connection) = &pad.service else { continue };
            let inputs = connection.inputs().unwrap_or_else(|e| {
                if !std::mem::replace(&mut failed, true) {
                    log!("input: a game pad gives no input: {e}");
                }
                Vec::new()
            });
            if inputs.is_empty() || !shared.active.load(Ordering::Relaxed) {
                continue;
            }
            idle = false;
            let events: Vec<PadEvent> = inputs.iter().filter_map(|i| pad.input(i.kind, i.code, i.value)).collect();
            if !events.is_empty() {
                shared.send(events.into_iter().chain([PadEvent::Input { id: pad.id, kind: EV_SYN, code: 0, value: 0 }]));
            }
        }
        if idle {
            std::thread::sleep(PAD_IDLE.saturating_sub(start.elapsed()));
        }
    }
}

fn scan_pads(service: &GamepadService, shared: &Shared, pads: &mut Vec<Pad>) -> tizenforge_app::Result<()> {
    let list = service.list()?;
    pads.retain(|pad| {
        let keep = list.iter().any(|g| g.uid == pad.uid);
        if !keep {
            pad_names().retain(|(id, _)| *id != pad.id);
            shared.send([PadEvent::Removed(pad.id)]);
        }
        keep
    });
    for gamepad in list {
        let known = pads.iter().position(|pad| pad.uid == gamepad.uid);
        if known.is_some_and(|i| pads[i].service.is_some()) {
            continue;
        }
        let connection = service.connect(&gamepad.uid)?;
        let ranges = STICKS
            .iter()
            .chain(&TRIGGERS)
            .filter_map(|&axis| connection.range(axis.into()).ok().filter(|(min, max)| max > min).map(|range| (axis, range)));
        let ranges = ranges.collect();
        if let Some(i) = known {
            pads[i].service = Some(connection);
            pads[i].ranges = ranges;
            continue;
        }
        let Some(slot) = (0..=u8::MAX).find(|&slot| !pads.iter().any(|pad| pad.id == PAD_ID_BASE + slot as c_int)) else { continue };
        let id = PAD_ID_BASE + slot as c_int;
        pad_names().push((id, gamepad.name.clone()));
        shared.send([PadEvent::Added(Box::new(Device::new(id, pad_info(slot, &gamepad.name, &gamepad.uid), None)))]);
        pads.push(Pad { id, uid: gamepad.uid, service: Some(connection), ranges });
    }
    Ok(())
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn battery_in_reads_the_hid_power_supply() {
        let dir = std::env::temp_dir().join(format!("atl-battery-{}", std::process::id()));
        let supply = dir.join("power_supply/ps-controller-battery-00:11");
        std::fs::create_dir_all(&supply).unwrap();
        std::fs::write(supply.join("capacity"), "75\n").unwrap();
        std::fs::write(supply.join("status"), "Discharging\n").unwrap();
        assert_eq!(battery_in(&dir), Some((75, 3)));
        std::fs::write(supply.join("status"), "Full\n").unwrap();
        std::fs::remove_file(supply.join("capacity")).unwrap();
        assert_eq!(battery_in(&dir), Some((-1, 5)));
        std::fs::write(supply.join("present"), "0\n").unwrap();
        assert_eq!(battery_in(&dir), None);
        assert_eq!(battery_in(&dir.join("missing")), None);
        std::fs::remove_dir_all(&dir).unwrap();
    }

    #[test]
    fn pad_input_gives_the_codes_of_the_xbox_360_layout() {
        let pad = Pad { id: PAD_ID_BASE, uid: String::new(), service: None, ranges: HashMap::from([(0, (0, 255)), (2, (0, 255))]) };
        let event = |kind, code, value| match pad.input(kind, code, value) {
            Some(PadEvent::Input { kind, code, value, .. }) => Some((kind, code, value)),
            _ => None,
        };
        assert_eq!(event(KIND_BUTTON, 0, 1), Some((EV_KEY, 304, 1)));
        assert_eq!(event(KIND_BUTTON, 14, 0), Some((EV_KEY, 316, 0)));
        assert_eq!(event(KIND_BUTTON, 6, 1), None);
        assert_eq!(event(KIND_AXIS, 0, 0), Some((EV_ABS, 0, -32768)));
        assert_eq!(event(KIND_AXIS, 0, 255), Some((EV_ABS, 0, 32767)));
        assert_eq!(event(KIND_AXIS, 2, 255), Some((EV_ABS, 2, 1023)));
        assert_eq!(event(KIND_AXIS, 3, 32767), Some((EV_ABS, 3, 32767)));
        assert_eq!(event(KIND_AXIS, 17, -1), Some((EV_ABS, 17, -1)));
        let info = pad_info(0, "pad", "uid");
        assert!(info.has_key(304) && info.has_axis(5) && info.has_axis(16) && !info.has_key(312));
    }
}
