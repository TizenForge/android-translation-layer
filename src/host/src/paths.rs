// Paths of the TV packages. Tizen 4 and newer install a package in `/opt/usr/apps`; Tizen 3 exposes the installed
// packages through `/opt/usr/home/owner/apps_rw` (and `/home` links to `/opt/usr/home`).

/// The candidate folders of an installed Tizen package, in the order that Tizen 4 and newer and then Tizen 3 accept.
pub fn package_roots(package: &str) -> Vec<String> {
    if package.is_empty() || package.contains('/') {
        return Vec::new();
    }
    ["/opt/usr/apps", "/usr/apps", "/opt/usr/home/owner/apps_rw", "/home/owner/apps_rw"]
        .iter()
        .map(|root| format!("{root}/{package}"))
        .collect()
}

/// The shared resource folder of a package that exists, for example for its signer certificate or its APK.
pub fn shared_res_folder(package: &str) -> Option<String> {
    package_roots(package).into_iter().map(|root| format!("{root}/shared/res")).find(|path| std::path::Path::new(path).is_dir())
}

/// The folder that holds the APK files of a wrapper package.
pub fn shared_apk_folder(package: &str) -> Option<String> {
    shared_res_folder(package).map(|folder| format!("{folder}/app"))
}

/// Finds a library by name in the given folders. An absolute path is already resolved.
pub fn find_library(name: &str, dirs: &[String]) -> Option<String> {
    if name.contains('/') {
        return None;
    }
    dirs.iter().map(|dir| format!("{}/{}", dir.trim_end_matches('/'), name)).find(|path| std::path::Path::new(path).is_file())
}

#[cfg(test)]
mod tests {
    use super::{find_library, package_roots, shared_apk_folder};

    #[test]
    fn the_package_roots_cover_tizen_3_and_later() {
        let roots = package_roots("org.example.app");
        assert_eq!(roots.first().map(String::as_str), Some("/opt/usr/apps/org.example.app"));
        assert!(roots.iter().any(|root| root == "/opt/usr/home/owner/apps_rw/org.example.app"));
        assert!(package_roots("").is_empty());
        assert!(package_roots("a/b").is_empty());
    }

    #[test]
    fn a_library_is_found_in_the_search_folders() {
        let base = std::env::temp_dir().join(format!("atl-paths-{}", std::process::id()));
        let _ = std::fs::remove_dir_all(&base);
        let first = base.join("first");
        let second = base.join("second");
        std::fs::create_dir_all(&first).unwrap();
        std::fs::create_dir_all(&second).unwrap();
        std::fs::write(second.join("libone.so"), b"x").unwrap();
        let dirs = vec![first.to_string_lossy().into_owned(), second.to_string_lossy().into_owned()];
        assert_eq!(find_library("libone.so", &dirs), Some(second.join("libone.so").to_string_lossy().into_owned()));
        assert_eq!(find_library("libtwo.so", &dirs), None);
        assert_eq!(find_library("/absolute/libone.so", &dirs), None);
        let _ = std::fs::remove_dir_all(&base);
    }

    #[test]
    fn an_absent_package_has_no_apk_folder() {
        assert!(shared_apk_folder("org.example.absent.package.invalid").is_none());
    }
}
