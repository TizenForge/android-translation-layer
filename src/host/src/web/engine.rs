//! The Chromium version of the web engine, from the files of the TV.

use std::ffi::{CString, c_char};
use std::sync::OnceLock;

use tizenforge_webview::{Chromium, chromium, chromium_major};

use crate::backend::{c_text, log};

/// Tizen 7 has Chromium 94. Apps get this version there and on newer engines.
const REPORTED: (u32, &str) = (94, "94.0.4606.31");
/// From Chromium 76, the network service handles the requests. An older engine calls the intercept callback on its IO
/// thread, and no request of the process continues until the answer.
const NETWORK_SERVICE: u32 = 76;

/// The version for the apps. `chromium` reads a large file, so it runs only when the engine can be older.
fn reported(major: Option<u32>, chromium: impl FnOnce() -> Option<Chromium>) -> String {
    let older = if major.is_some_and(|major| major >= REPORTED.0) { None } else { chromium() };
    older.filter(|chromium| chromium.major < REPORTED.0).map_or_else(|| REPORTED.1.to_owned(), |chromium| chromium.version)
}

fn version() -> &'static CString {
    static VERSION: OnceLock<CString> = OnceLock::new();
    VERSION.get_or_init(|| {
        let version = reported(chromium_major(), chromium);
        log!("webview: Chromium {version} for the apps");
        c_text(&version)
    })
}

fn is_before_network_service(version: &str) -> bool {
    version.split('.').next().and_then(|major| major.parse().ok()).is_some_and(|major: u32| major < NETWORK_SERVICE)
}

pub(super) fn intercepts_on_io_thread() -> bool {
    is_before_network_service(&version().to_string_lossy())
}

#[unsafe(no_mangle)]
extern "C" fn atltv_web_engine_version() -> *const c_char {
    version().as_ptr()
}

#[cfg(test)]
mod tests {
    use super::*;

    fn engine(major: u32, version: &str) -> Option<Chromium> {
        Some(Chromium { major, version: version.into() })
    }

    #[test]
    fn only_an_older_engine_reports_its_own_version() {
        assert_eq!(reported(None, || engine(63, "63.0.3239.0")), "63.0.3239.0");
        assert_eq!(reported(Some(76), || engine(76, "76.0.3809.146")), "76.0.3809.146");
        assert_eq!(reported(None, || None), "94.0.4606.31");
        for major in [94, 120] {
            assert_eq!(reported(Some(major), || panic!("the large file is not necessary")), "94.0.4606.31");
        }
    }

    #[test]
    fn only_the_old_network_code_blocks_its_io_thread() {
        for (version, old) in [("56.0.2924.0", true), ("69.0.3497.128", true), ("76.0.3809.146", false), ("94.0.4606.31", false)] {
            assert_eq!(is_before_network_service(version), old, "{version}");
        }
    }
}
