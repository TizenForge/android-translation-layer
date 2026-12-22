//! The tuner and the HDMI ports of the TV. The desktop build has one device, at HDMI 1.

use std::ffi::{c_char, c_int};

use crate::backend::{backend, log};
use crate::system::copy_text;

#[cfg(target_arch = "arm")]
mod tv {
    use std::sync::Mutex;

    use tizenforge_system::{InputSource, Inputs};

    use crate::backend::lock;

    static WATCHED: Mutex<bool> = Mutex::new(false);

    pub fn list() -> Result<String, String> {
        let inputs = Inputs::list().map_err(|e| e.to_string())?;
        let line = |input: &tizenforge_system::Input| {
            let port = match input.source {
                InputSource::Tv => 0,
                InputSource::Hdmi(port) => port,
                InputSource::Other(_) => return None,
            };
            let name = input.name.as_deref().or(input.detected_name.as_deref()).unwrap_or_default();
            let icon = input.icon.as_ref().filter(|path| path.is_file()).map(|path| path.to_string_lossy()).unwrap_or_default();
            Some(super::line(port, input.connected, name, &icon))
        };
        Ok(inputs.iter().filter_map(line).collect())
    }

    pub fn select(port: u8) -> Result<(), String> {
        let source = if port == 0 { InputSource::Tv } else { InputSource::Hdmi(port) };
        Inputs::select(source).map_err(|e| e.to_string())
    }

    pub fn watch() -> Result<(), String> {
        let mut watched = lock(&WATCHED);
        if !*watched {
            let app = crate::speech::application().ok_or("there is no application")?;
            // The watch stays until the process ends.
            std::mem::forget(Inputs::watch(app).map_err(|e| e.to_string())?);
            *watched = true;
        }
        Ok(())
    }
}
#[cfg(target_arch = "arm")]
use tv::{list, select, watch};

#[cfg(not(target_arch = "arm"))]
mod desktop {
    use std::sync::atomic::{AtomicBool, Ordering};

    /// HDMI 2 gets a device when the test simulates a change.
    static SECOND: AtomicBool = AtomicBool::new(false);

    #[allow(clippy::unnecessary_wraps)]
    pub fn list() -> Result<String, String> {
        let second = SECOND.load(Ordering::Acquire);
        let inputs = [(0, true, ""), (1, true, "Console"), (2, second, ""), (3, false, ""), (4, false, "")];
        Ok(inputs.iter().map(|&(port, connected, name)| super::line(port, connected, name, "")).collect())
    }

    pub fn select(port: u8) -> Result<(), String> {
        if port <= 4 { Ok(()) } else { Err(format!("the TV has no HDMI port {port}")) }
    }

    #[allow(clippy::unnecessary_wraps)]
    pub fn watch() -> Result<(), String> {
        Ok(())
    }

    /// Connects or disconnects the device at HDMI 2 in the desktop build.
    #[unsafe(no_mangle)]
    extern "C" fn atltv_desktop_inputs() {
        SECOND.fetch_xor(true, Ordering::AcqRel);
        super::changed();
    }
}
#[cfg(not(target_arch = "arm"))]
use desktop::{list, select, watch};

/// The app module calls this on the main thread for `SystemEvent::InputsChanged`.
pub fn changed() {
    // SAFETY: the backend gives a table of valid functions.
    unsafe { (backend().inputs_changed)() };
}

/// One input for `atltv_tv_inputs`.
fn line(port: u8, connected: bool, name: &str, icon: &str) -> String {
    format!("{port}\t{}\t{}\t{icon}\n", c_int::from(connected), name.replace(['\t', '\n'], " ").trim())
}

/// Writes the inputs of the TV into `out` of `size` bytes and gives the length of the whole text.
///
/// # Safety
/// `out` is NULL or has `size` writable bytes.
#[unsafe(no_mangle)]
unsafe extern "C" fn atltv_tv_inputs(out: *mut c_char, size: usize) -> usize {
    let inputs = list().unwrap_or_else(|e| {
        log!("inputs: no list: {e}");
        String::new()
    });
    // SAFETY: the caller gives the buffer.
    unsafe { copy_text(&inputs, out, size) }
}

/// Starts a watch of the inputs, which calls `inputs_changed` of the backend.
#[unsafe(no_mangle)]
extern "C" fn atltv_watch_inputs() -> bool {
    watch().inspect_err(|e| log!("inputs: no watch: {e}")).is_ok()
}

#[unsafe(no_mangle)]
extern "C" fn atltv_select_input(port: c_int) -> bool {
    log!("inputs: select {port}");
    let selected = u8::try_from(port).map_err(|e| e.to_string()).and_then(select);
    selected.inspect_err(|e| log!("inputs: no input {port}: {e}")).is_ok()
}

#[cfg(test)]
mod tests {
    use super::line;

    #[test]
    fn line_has_one_row() {
        assert_eq!(line(2, true, " My\tbox\n", "/i.png"), "2\t1\tMy box\t/i.png\n");
        assert_eq!(line(0, false, "", ""), "0\t0\t\t\n");
    }
}
