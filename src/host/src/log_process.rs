use std::os::fd::{AsRawFd, OwnedFd};
use std::os::unix::process::CommandExt;
use std::process::{Command, Stdio};

/// A write to a file on the TV disk can block for more than one second, and then each thread that logs stops. Another
/// process does these writes and gets the last lines also after a crash.
pub fn spawn(file: OwnedFd) -> std::io::Result<OwnedFd> {
    let (reader, writer) = std::io::pipe()?;
    unsafe { libc::fcntl(writer.as_raw_fd(), libc::F_SETPIPE_SZ, 1 << 20) };
    let mut child = Command::new("cat").stdin(reader).stdout(file).stderr(Stdio::null()).process_group(0).spawn()?;
    std::thread::spawn(move || child.wait());
    Ok(writer.into())
}

#[cfg(test)]
mod tests {
    use super::*;
    use std::io::Write;
    use std::time::{Duration, Instant};

    #[test]
    fn the_log_process_writes_all_lines_after_the_pipe_closes() {
        let path = std::env::temp_dir().join(format!("atl-log-{}", std::process::id()));
        let mut log = std::fs::File::from(spawn(std::fs::File::create(&path).unwrap().into()).unwrap());
        let text = "line\n".repeat(100_000);
        log.write_all(text.as_bytes()).unwrap();
        drop(log);
        let end = Instant::now() + Duration::from_secs(120);
        while std::fs::metadata(&path).unwrap().len() < text.len() as u64 && Instant::now() < end {
            std::thread::sleep(Duration::from_millis(5));
        }
        let written = std::fs::read_to_string(&path).unwrap();
        std::fs::remove_file(&path).unwrap();
        assert!(written == text);
    }
}
