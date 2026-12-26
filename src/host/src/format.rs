//! The codec formats and the packet framing that the TV player needs.

use tizenforge_media::{AudioCodec, AudioDecoderCodec, EsStream, VideoCodec};

#[derive(Debug, Clone, Copy, PartialEq, Eq)]
pub enum Format {
    H264,
    Hevc,
    Vp8,
    Vp9,
    Av1,
    Aac,
    Ac3,
    Eac3,
    Opus,
    Mp3,
    Dts,
    TrueHd,
    Flac,
    Alac,
    Vorbis,
}

impl Format {
    /// The format of a codec name of the Java MediaCodec and the NDK.
    pub fn of_name(name: &str) -> Option<Format> {
        Some(match name {
            "h264" => Format::H264,
            "hevc" => Format::Hevc,
            "vp8" => Format::Vp8,
            "vp9" => Format::Vp9,
            "av1" => Format::Av1,
            "aac" => Format::Aac,
            "ac3" => Format::Ac3,
            "eac3" => Format::Eac3,
            "opus" => Format::Opus,
            "mp3" => Format::Mp3,
            "dts" | "dts.hd" => Format::Dts,
            "truehd" => Format::TrueHd,
            "flac" => Format::Flac,
            "alac" => Format::Alac,
            "vorbis" => Format::Vorbis,
            _ => return None,
        })
    }

    pub fn stream(self) -> EsStream {
        if self.video().is_some() { EsStream::Video } else { EsStream::Audio }
    }

    pub fn video(self) -> Option<VideoCodec> {
        Some(match self {
            Format::H264 => VideoCodec::H264,
            Format::Hevc => VideoCodec::Hevc,
            Format::Vp8 => VideoCodec::Vp8,
            Format::Vp9 => VideoCodec::Vp9,
            Format::Av1 => VideoCodec::Av1,
            _ => return None,
        })
    }

    pub fn audio(self) -> Option<AudioCodec> {
        Some(match self {
            Format::Aac => AudioCodec::Aac,
            Format::Ac3 => AudioCodec::Ac3,
            Format::Eac3 => AudioCodec::Eac3,
            Format::Opus => AudioCodec::Opus,
            Format::Mp3 => AudioCodec::Mp3,
            _ => {
                self.software()?;
                AudioCodec::PcmS32
            }
        })
    }

    /// The decoder on the CPU for a format that the player does not have. The player then gets PCM.
    pub fn software(self) -> Option<AudioDecoderCodec> {
        Some(match self {
            Format::Dts => AudioDecoderCodec::Dts,
            Format::TrueHd => AudioDecoderCodec::TrueHd,
            Format::Flac => AudioDecoderCodec::Flac,
            Format::Alac => AudioDecoderCodec::Alac,
            Format::Vorbis => AudioDecoderCodec::Vorbis,
            _ => return None,
        })
    }

    pub fn name(self) -> &'static str {
        match self {
            Format::H264 => "H.264",
            Format::Hevc => "HEVC",
            Format::Vp8 => "VP8",
            Format::Vp9 => "VP9",
            Format::Av1 => "AV1",
            Format::Aac => "AAC",
            Format::Ac3 => "AC-3",
            Format::Eac3 => "E-AC-3",
            Format::Opus => "Opus",
            Format::Mp3 => "MP3",
            Format::Dts => "DTS",
            Format::TrueHd => "TrueHD",
            Format::Flac => "FLAC",
            Format::Alac => "ALAC",
            Format::Vorbis => "Vorbis",
        }
    }

    fn has_start_codes(self) -> bool {
        matches!(self, Format::H264 | Format::Hevc)
    }

    fn is_random_access(self, nal_header: u8) -> bool {
        if self == Format::Hevc {
            let kind = (nal_header >> 1) & 0x3f;
            return (16..=21).contains(&kind);
        }
        nal_header & 0x1f == 5
    }

    fn has_random_access(self, data: &[u8]) -> bool {
        data.windows(4).any(|w| w[..3] == [0, 0, 1] && self.is_random_access(w[3]))
    }
}

/// The frame rate as a fraction. The rates of NTSC are the only common ones that are not a whole number.
pub fn frame_rate(fps: f32) -> (u32, u32) {
    let whole = fps.ceil();
    if whole > fps && (whole * 1000.0 / 1001.0 - fps).abs() < 0.01 {
        return (whole as u32 * 1000, 1001);
    }
    if whole == fps { (fps as u32, 1) } else { ((fps * 1000.0).round() as u32, 1000) }
}

pub const ADTS_RATES: [i32; 13] = [96000, 88200, 64000, 48000, 44100, 32000, 24000, 22050, 16000, 12000, 11025, 8000, 7350];

/// The ADTS header of an AAC stream without the frame length, and the index of its rate in `ADTS_RATES`.
pub fn adts_header(config: &[u8], sample_rate: i32, channels: i32) -> ([u8; 7], usize) {
    let mut object_type = 2;
    let mut rate_index = ADTS_RATES.iter().position(|&rate| rate == sample_rate).unwrap_or(3);
    let mut channel_config = channels;
    if config.len() >= 2 {
        object_type = (config[0] >> 3) as i32;
        rate_index = (((config[0] & 7) << 1) | (config[1] >> 7)) as usize;
        channel_config = ((config[1] >> 3) & 15) as i32;
        // HE-AAC (SBR, PS): ADTS carries the AAC-LC core at the core rate, and the decoder finds the SBR data itself.
        if (object_type == 5 || object_type == 29) && config.len() >= 3 {
            object_type = ((config[2] >> 2) & 31) as i32;
        }
        if !(1..=4).contains(&object_type) {
            object_type = 2;
        }
        if rate_index > 12 {
            rate_index = 3;
        }
    }
    let header = [
        0xff,
        0xf1,
        (((object_type - 1) << 6) | ((rate_index as i32) << 2) | ((channel_config >> 2) & 1)) as u8,
        ((channel_config & 3) << 6) as u8,
        0,
        0x1f,
        0xfc,
    ];
    (header, rate_index)
}

/// AC-3 frames have 1536 samples. An E-AC-3 packet can hold more sync frames, and the dependent substreams add no samples.
pub fn dolby_samples(format: Format, data: &[u8]) -> i32 {
    if format == Format::Ac3 {
        return 1536;
    }
    const BLOCK_COUNTS: [i32; 4] = [1, 2, 3, 6];
    let mut samples = 0;
    let mut at = 0;
    while at + 5 <= data.len() && data[at] == 0x0b && data[at + 1] == 0x77 {
        let stream_type = data[at + 2] >> 6;
        let frame_size = (((((data[at + 2] & 7) as usize) << 8) | data[at + 3] as usize) + 1) * 2;
        let blocks = if data[at + 4] >> 6 == 3 { 6 } else { BLOCK_COUNTS[((data[at + 4] >> 4) & 3) as usize] };
        if stream_type != 1 {
            samples += 256 * blocks;
        }
        at += frame_size;
    }
    if samples > 0 { samples } else { 1536 }
}

/// MPEG audio frames have 1152 samples, but 576 for Layer III of MPEG-2 and 2.5, and 384 for Layer I.
pub fn mpeg_audio_samples(data: &[u8]) -> i32 {
    if data.len() < 4 || data[0] != 0xff || data[1] & 0xe0 != 0xe0 {
        return 1152;
    }
    let version = (data[1] >> 3) & 3;
    let layer = (data[1] >> 1) & 3;
    match layer {
        3 => 384,
        1 if version != 3 => 576,
        _ => 1152,
    }
}

/// Samples at 48 kHz in one Opus packet, from its TOC byte (RFC 6716, 3.1).
pub fn opus_samples(data: &[u8]) -> i32 {
    let Some(&toc) = data.first() else { return 960 };
    let config = (toc >> 3) as usize;
    const SILK: [i32; 4] = [480, 960, 1920, 2880];
    const HYBRID: [i32; 2] = [480, 960];
    const CELT: [i32; 4] = [120, 240, 480, 960];
    let frame = if config < 12 {
        SILK[config & 3]
    } else if config < 16 {
        HYBRID[config & 1]
    } else {
        CELT[config & 3]
    };
    let frames = match toc & 3 {
        0 => 1,
        1 | 2 => 2,
        _ => data.get(1).map_or(1, |count| (count & 0x3f) as i32),
    };
    (frame * frames.max(1)).min(5760)
}

/// The smaller decoder of a TV refuses an H.264 stream with more reference frames than level 4.2 allows.
pub fn needs_large_decoder(format: Format, config: &[u8]) -> bool {
    const LEVEL_5: u8 = 50;
    format == Format::H264 && config.windows(7).any(|w| w[..3] == [0, 0, 1] && w[3] & 0x1f == 7 && w[6] >= LEVEL_5)
}

/// The packet that the player gets for a video frame: Annex B formats get an access unit delimiter, and the codec
/// configuration before a random access frame.
pub fn video_packet<'a>(format: Format, config: &[u8], data: &'a [u8], packet: &'a mut Vec<u8>) -> &'a [u8] {
    if !format.has_start_codes() {
        return data;
    }
    packet.clear();
    const AUD: [u8; 6] = [0, 0, 0, 1, 9, 0xf0];
    const AUD_HEVC: [u8; 7] = [0, 0, 0, 1, 0x46, 0x01, 0x50];
    packet.extend_from_slice(if format == Format::Hevc { &AUD_HEVC } else { &AUD });
    if format.has_random_access(data) {
        packet.extend_from_slice(config);
    }
    packet.extend_from_slice(data);
    packet
}

/// Tells if an AAC packet of `length` bytes already starts with its ADTS header, as with `MediaFormat.KEY_IS_ADTS`.
pub fn has_adts_header(data: &[u8], length: usize) -> bool {
    let [0xff, layer, _, high, middle, low, _, ..] = *data else { return false };
    let frame = usize::from(high & 3) << 11 | usize::from(middle) << 3 | usize::from(low >> 5);
    layer & 0xf6 == 0xf0 && frame == length
}

/// An AAC frame with its ADTS header.
pub fn adts_packet(header: &[u8; 7], data: &[u8], packet: &mut Vec<u8>) {
    let length = data.len() + 7;
    let mut header = *header;
    header[3] = (header[3] & 0xfc) | ((length >> 11) & 3) as u8;
    header[4] = ((length >> 3) & 0xff) as u8;
    header[5] = (((length & 7) << 5) | 0x1f) as u8;
    packet.clear();
    packet.extend_from_slice(&header);
    packet.extend_from_slice(data);
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn frame_rates_are_exact_fractions() {
        assert_eq!(frame_rate(24.0), (24, 1));
        assert_eq!(frame_rate(23.976), (24000, 1001));
        assert_eq!(frame_rate(23.976_025), (24000, 1001));
        assert_eq!(frame_rate(29.97), (30000, 1001));
        assert_eq!(frame_rate(59.94), (60000, 1001));
        assert_eq!(frame_rate(12.5), (12500, 1000));
    }

    #[test]
    fn a_key_frame_gets_the_delimiter_and_the_configuration() {
        let mut packet = Vec::new();
        video_packet(Format::H264, &[0, 0, 0, 1, 0x67], &[0, 0, 0, 1, 0x65, 1], &mut packet);
        assert_eq!(packet, [0, 0, 0, 1, 9, 0xf0, 0, 0, 0, 1, 0x67, 0, 0, 0, 1, 0x65, 1]);
        video_packet(Format::Hevc, &[7], &[0, 0, 1, 0x02, 1], &mut packet);
        assert_eq!(packet, [0, 0, 0, 1, 0x46, 0x01, 0x50, 0, 0, 1, 0x02, 1]);
        video_packet(Format::Hevc, &[7], &[0, 0, 1, 19 << 1, 1], &mut packet);
        assert_eq!(packet[7], 7);
    }

    #[test]
    fn the_level_of_h264_selects_the_decoder() {
        let config = |level| [0, 0, 0, 1, 0x67, 100, 0, level, 0xac, 0, 0, 0, 1, 0x68];
        assert!(needs_large_decoder(Format::H264, &config(51)));
        assert!(!needs_large_decoder(Format::H264, &config(42)));
        assert!(!needs_large_decoder(Format::Hevc, &config(51)));
        assert!(!needs_large_decoder(Format::H264, &[]));
    }

    #[test]
    fn unframed_video_borrows_input() {
        let data = [1, 2];
        let mut scratch = vec![3];
        for format in [Format::Vp8, Format::Vp9, Format::Av1] {
            let packet = video_packet(format, &[7], &data, &mut scratch);
            assert!(std::ptr::eq(packet, &data[..]));
            assert_eq!(scratch, [3]);
        }
    }

    #[test]
    fn the_adts_header_has_the_frame_length() {
        // AAC-LC, 44.1 kHz, stereo.
        let (header, rate) = adts_header(&[0x12, 0x10], 44100, 2);
        assert_eq!((header, rate), ([0xff, 0xf1, 0x50, 0x80, 0, 0x1f, 0xfc], 4));
        let mut packet = Vec::new();
        adts_packet(&header, &[0; 300], &mut packet);
        assert_eq!(&packet[3..6], &[0x80, 0x26, 0x7f]);
        assert!(has_adts_header(&packet, 307));
        assert!(!has_adts_header(&packet, 300));
        assert!(!has_adts_header(&packet[7..], 300));
        assert!(!has_adts_header(&[], 307));
        // HE-AAC with the explicit core object type gives the AAC-LC core.
        assert_eq!(adts_header(&[0x2b, 0x92, 0x08], 48000, 2).0[2] >> 6, 1);
    }

    #[test]
    fn the_audio_packets_give_their_sample_counts() {
        assert_eq!(dolby_samples(Format::Ac3, &[]), 1536);
        // E-AC-3 sync frames of 6 blocks and 6 bytes: two independent frames, and one with a dependent substream.
        let independent = [0x0b, 0x77, 0x00, 0x02, 0xc0, 0];
        let dependent = [0x0b, 0x77, 0x40, 0x02, 0xc0, 0];
        assert_eq!(dolby_samples(Format::Eac3, &[independent, independent].concat()), 3072);
        assert_eq!(dolby_samples(Format::Eac3, &[independent, dependent].concat()), 1536);
        assert_eq!(mpeg_audio_samples(&[0xff, 0xf3, 0, 0]), 576);
        assert_eq!(mpeg_audio_samples(&[0xff, 0xfb, 0, 0]), 1152);
        assert_eq!(opus_samples(&[0xfc]), 960);
        assert_eq!(opus_samples(&[0xf9]), 1920);
        assert_eq!(opus_samples(&[0x1b, 0x03]), 5760);
    }
}
