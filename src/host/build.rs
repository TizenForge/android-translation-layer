// The backend names the host in DT_NEEDED, and the loader finds the loaded host by this name.
fn main() {
    println!("cargo:rustc-cdylib-link-arg=-Wl,-soname,libatl_host.so");
}
