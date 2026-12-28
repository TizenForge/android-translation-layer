// The fonts that the fontconfig of the TV and of the app libraries read from $XDG_DATA_HOME/fonts.
// The native host of Tizen 3 uses the glibc of the TV, so the fontconfig of the TV gets the newer FreeType of ATL. The two
// have different structures for a named style, and fontconfig then crashes on a variable font.
use super::{join, loader};
use std::fs::File;
use std::io::{Read, Result};
use std::os::unix::fs::symlink;
use std::path::Path;

/// Gives the folder for XDG_DATA_HOME.
pub fn data_home(atl_dir: &str, data_dir: &str) -> String {
    if !loader::native_host() {
        return String::from(atl_dir);
    }
    let home = join(data_dir, "static-fonts");
    if let Err(e) = link_static_fonts(Path::new(&join(atl_dir, "fonts")), &Path::new(&home).join("fonts")) {
        log!("fonts: no links in {home}: {e}");
    }
    home
}

fn link_static_fonts(fonts: &Path, links: &Path) -> Result<()> {
    // A runtime update can change the fonts.
    if links.exists() {
        std::fs::remove_dir_all(links)?;
    }
    std::fs::create_dir_all(links)?;
    for font in std::fs::read_dir(fonts)? {
        let font = font?;
        if is_static(&font.path()).unwrap_or(false) {
            symlink(font.path(), links.join(font.file_name()))?;
        }
    }
    Ok(())
}

/// False for a variable font, which has a table `fvar`, and for a file that is not a single font.
fn is_static(path: &Path) -> Result<bool> {
    let mut file = File::open(path)?;
    let mut header = [0; 12];
    file.read_exact(&mut header)?;
    if !matches!(&header[..4], [0, 1, 0, 0] | b"OTTO" | b"true") {
        return Ok(false);
    }
    let mut tables = vec![0; usize::from(u16::from_be_bytes([header[4], header[5]])) * 16];
    file.read_exact(&mut tables)?;
    Ok(tables.as_chunks::<16>().0.iter().all(|table| &table[..4] != b"fvar"))
}

#[cfg(test)]
mod tests {
    use super::*;

    fn font(tables: &[&[u8; 4]]) -> Vec<u8> {
        let mut out = vec![0, 1, 0, 0, 0, tables.len() as u8, 0, 0, 0, 0, 0, 0];
        for table in tables {
            out.extend_from_slice(*table);
            out.extend_from_slice(&[0; 12]);
        }
        out
    }

    #[test]
    fn only_static_fonts_get_a_link() {
        let dir = std::env::temp_dir().join(format!("atl-fonts-{}", std::process::id()));
        let (fonts, links) = (dir.join("fonts"), dir.join("home/fonts"));
        std::fs::create_dir_all(&fonts).unwrap();
        std::fs::write(fonts.join("Static.ttf"), font(&[b"cmap", b"glyf"])).unwrap();
        std::fs::write(fonts.join("Variable.ttf"), font(&[b"cmap", b"fvar"])).unwrap();
        std::fs::write(fonts.join("fonts.xml"), "<?xml version=\"1.0\"?>").unwrap();
        for _ in 0..2 {
            link_static_fonts(&fonts, &links).unwrap();
            let names: Vec<_> = std::fs::read_dir(&links).unwrap().map(|link| link.unwrap().file_name()).collect();
            assert_eq!(names, ["Static.ttf"]);
        }
        assert!(links.join("Static.ttf").is_file());
        std::fs::remove_dir_all(dir).unwrap();
    }
}
