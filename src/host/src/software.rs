//! The audio decoders on the CPU: the ones of the TV, and the ones of the private FFmpeg of ATL that the TV does not have.

use std::fs;
use std::io;
use std::os::unix::fs::MetadataExt;
use std::path::Path;
use std::sync::OnceLock;

use tizenforge_media::{AudioDecoder, AudioDecoderCodec};

use crate::backend::{backend, log, text_of};
use crate::format::Format;

const NAMES: [&str; 5] = ["dts", "truehd", "flac", "alac", "vorbis"];

fn codec(name: &str) -> Option<AudioDecoderCodec> {
    Format::of_name(name)?.software()
}

/// Gives true when the TV or ATL has the decoder.
pub fn has(codec: AudioDecoderCodec) -> bool {
    static TV: OnceLock<Vec<AudioDecoderCodec>> = OnceLock::new();
    static APP: OnceLock<Vec<AudioDecoderCodec>> = OnceLock::new();
    TV.get_or_init(tv).contains(&codec)
        || APP.get_or_init(|| decoders("ATL", AudioDecoder::app_decoders()).unwrap_or_default()).contains(&codec)
}

fn decoders<E: std::fmt::Display>(owner: &str, found: Result<Vec<AudioDecoderCodec>, E>) -> Option<Vec<AudioDecoderCodec>> {
    match found {
        Ok(found) => {
            log!("media: the software decoders of {owner}: {found:?}");
            Some(found)
        }
        Err(e) => {
            log!("media: no software decoders of {owner}: {e}");
            None
        }
    }
}

fn tv() -> Vec<AudioDecoderCodec> {
    let Some(library) =
        ["/usr/lib", "/usr/lib64"].iter().map(|dir| Path::new(dir).join("libavcodec_common.so.55")).find(|path| path.exists())
    else {
        return Vec::new();
    };
    let cache = unsafe { text_of((backend().media_data_dir)()) } + "software-decoders";
    cached(&library, Path::new(&cache), || decoders("the TV", AudioDecoder::tv_decoders()))
}

/// Each app reads the codec list at its start, and the library of the TV has 10 MB. So the app asks the library once, and
/// again only after the firmware changed the file.
fn cached(library: &Path, cache: &Path, ask: impl FnOnce() -> Option<Vec<AudioDecoderCodec>>) -> Vec<AudioDecoderCodec> {
    let key = fs::metadata(library).map(|file| format!("{NAMES:?} {} {}.{}", file.len(), file.mtime(), file.mtime_nsec()));
    if let Ok(key) = &key
        && let Ok(text) = fs::read_to_string(cache)
        && let Some((old, found)) = text.split_once('\n')
        && old == key
    {
        return found.split_whitespace().filter_map(codec).collect();
    }
    let Some(found) = ask() else { return Vec::new() };
    if let Ok(key) = key {
        let names: Vec<&str> = NAMES.into_iter().filter(|name| codec(name).is_some_and(|codec| found.contains(&codec))).collect();
        if let Err(e) = write(cache, &format!("{key}\n{}\n", names.join(" "))) {
            log!("media: the list of the software decoders: {e}");
        }
    }
    found
}

/// Two processes of an app can write at the same time, so the file gets its name when it is complete.
fn write(path: &Path, text: &str) -> io::Result<()> {
    let part = path.with_extension(std::process::id().to_string());
    fs::write(&part, text)?;
    fs::rename(&part, path)
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn the_library_is_asked_once_for_each_firmware() {
        let folder = std::env::temp_dir().join(format!("atl-software-{}", std::process::id()));
        fs::create_dir_all(&folder).unwrap();
        let (library, cache) = (folder.join("library"), folder.join("decoders"));
        fs::write(&library, "1").unwrap();
        let all: Vec<AudioDecoderCodec> = NAMES.into_iter().filter_map(codec).collect();
        assert_eq!(all.len(), NAMES.len());
        // A library that does not open now can open later.
        assert_eq!(cached(&library, &cache, || None), []);
        assert_eq!(cached(&library, &cache, || Some(all.clone())), all);
        assert_eq!(cached(&library, &cache, || panic!("the cache has the answer")), all);
        fs::write(&library, "22").unwrap();
        assert_eq!(cached(&library, &cache, || Some(vec![])), []);
        assert_eq!(cached(&library, &cache, || panic!("the cache has the answer")), []);
        fs::remove_dir_all(&folder).unwrap();
    }

    /// The check `ffmpeg` gives the private FFmpeg and the packets of a clip for each of its decoders. The first packet is
    /// the codec data, and each packet has its size before it.
    #[test]
    fn the_private_ffmpeg_decodes() {
        let (Ok(library), Ok(clips)) = (std::env::var("ATL_TEST_FFMPEG"), std::env::var("ATL_TEST_PACKETS")) else { return };
        AudioDecoder::set_app_library(library.leak());
        assert_eq!(AudioDecoder::app_decoders().unwrap(), [AudioDecoderCodec::Flac, AudioDecoderCodec::Alac, AudioDecoderCodec::Vorbis]);
        // A developer can also run the test with the files of a TV, and then the decoders of the TV are the first choice.
        let tv = AudioDecoder::tv_decoders().unwrap_or_default();
        for (codec, own) in NAMES.into_iter().filter_map(codec).zip([false, false, true, true, true]) {
            assert_eq!(has(codec), own || tv.contains(&codec), "{codec:?}");
        }
        for name in ["flac", "alac", "vorbis"] {
            let file = fs::read(Path::new(&clips).join(name)).unwrap();
            let mut rest = &file[..];
            let mut packets = std::iter::from_fn(|| {
                let (size, tail) = rest.split_first_chunk()?;
                let (packet, tail) = tail.split_at(u32::from_le_bytes(*size) as usize);
                rest = tail;
                Some(packet)
            });
            let mut decoder = AudioDecoder::with_codec_data(codec(name).unwrap(), packets.next().unwrap()).unwrap();
            let mut samples = Vec::new();
            for packet in packets {
                let sound = decoder.decode(packet).unwrap();
                assert!(sound.data.is_empty() || (sound.sample_rate, sound.channels) == (48000, 2));
                samples.extend_from_slice(&sound.data);
            }
            let samples: Vec<i32> = samples.as_chunks().0.iter().map(|sample| i32::from_le_bytes(*sample)).collect();
            let expected: Vec<i32> = fs::read(Path::new(&clips).join(format!("{name}.pcm")))
                .unwrap()
                .as_chunks()
                .0
                .iter()
                .map(|sample| i32::from_le_bytes(*sample))
                .collect();
            // Vorbis is not exact, and its decoder gives the end padding too.
            let limit = if name == "vorbis" { 1 << 12 } else { 0 };
            assert!(expected.len() > 48000 && samples.len() >= expected.len(), "{name}: {} samples", samples.len());
            let worst = samples.iter().zip(&expected).map(|(a, b)| a.abs_diff(*b)).max();
            assert!(worst <= Some(limit), "{name}: {worst:?}");
        }
    }
}
