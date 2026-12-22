//! The picture size that a video packet announces.

use crate::format::Format;

struct Bits<'a> {
    data: &'a [u8],
    bit: usize,
    /// H.264 and HEVC put a byte 3 after two zero bytes, and it is not part of the data.
    escaped: bool,
}

impl Bits<'_> {
    fn new(data: &[u8], escaped: bool) -> Bits<'_> {
        Bits { data, bit: 0, escaped }
    }

    fn flag(&mut self) -> Option<bool> {
        let at = self.bit / 8;
        if self.escaped && self.bit.is_multiple_of(8) && at >= 2 && self.data.get(at - 2..=at) == Some(&[0, 0, 3]) {
            self.bit += 8;
        }
        let byte = self.data.get(self.bit / 8)?;
        let flag = byte >> (7 - self.bit % 8) & 1 == 1;
        self.bit += 1;
        Some(flag)
    }

    fn read(&mut self, count: usize) -> Option<u32> {
        (0..count).try_fold(0u32, |value, _| Some(value << 1 | self.flag()? as u32))
    }

    fn skip(&mut self, count: usize) -> Option<()> {
        (0..count).try_for_each(|_| self.flag().map(|_| ()))
    }

    /// An unsigned Exp-Golomb number.
    fn ue(&mut self) -> Option<u32> {
        let mut zeros = 0;
        while !self.flag()? {
            zeros += 1;
            if zeros > 31 {
                return None;
            }
        }
        Some((1u32 << zeros) - 1 + self.read(zeros)?)
    }

    fn se(&mut self) -> Option<i32> {
        let value = self.ue()?;
        Some(if value & 1 == 1 { (value / 2) as i32 + 1 } else { -((value / 2) as i32) })
    }
}

/// The size in a packet or in a codec configuration, or `None` when it announces no size.
pub fn video_size(format: Format, data: &[u8]) -> Option<(i32, i32)> {
    let (width, height) = match format {
        Format::H264 | Format::Hevc => nal_size(format, data)?,
        Format::Vp8 => vp8_size(data)?,
        Format::Vp9 => vp9_size(data)?,
        Format::Av1 => av1_size(data)?,
        _ => return None,
    };
    let valid = 1..=16384;
    (valid.contains(&width) && valid.contains(&height)).then_some((width as i32, height as i32))
}

/// The parameter sets come before the first slice, so the search does not read the picture data.
fn nal_size(format: Format, data: &[u8]) -> Option<(u32, u32)> {
    let mut size = None;
    let mut at = 0;
    while let Some(start) = data.get(at..)?.windows(3).position(|w| w == [0, 0, 1]) {
        at += start + 3;
        let nal = &data[at..];
        let Some(&header) = nal.first() else { break };
        if format == Format::Hevc {
            match header >> 1 & 0x3f {
                0..=31 => break,
                33 => size = hevc_size(nal.get(2..)?).or(size),
                _ => {}
            }
        } else {
            match header & 0x1f {
                1..=5 => break,
                7 => size = h264_size(&nal[1..]).or(size),
                _ => {}
            }
        }
    }
    size
}

fn cropped(size: u32, unit: u32, crop: [u32; 2]) -> Option<u32> {
    size.checked_sub(crop[0].checked_add(crop[1])?.checked_mul(unit)?)
}

fn h264_size(sps: &[u8]) -> Option<(u32, u32)> {
    let mut b = Bits::new(sps, true);
    let profile = b.read(8)?;
    b.skip(16)?;
    b.ue()?;
    let mut chroma = 1;
    if matches!(profile, 100 | 110 | 122 | 244 | 44 | 83 | 86 | 118 | 128 | 138 | 139 | 134 | 135) {
        chroma = b.ue()?;
        if chroma == 3 && b.flag()? {
            chroma = 0;
        }
        b.ue()?;
        b.ue()?;
        b.flag()?;
        if b.flag()? {
            let lists = if chroma == 3 { 12 } else { 8 };
            for list in 0..lists {
                if b.flag()? {
                    skip_scaling_list(&mut b, if list < 6 { 16 } else { 64 })?;
                }
            }
        }
    }
    b.ue()?;
    match b.ue()? {
        0 => {
            b.ue()?;
        }
        1 => {
            b.flag()?;
            b.se()?;
            b.se()?;
            for _ in 0..b.ue()? {
                b.se()?;
            }
        }
        _ => {}
    }
    b.ue()?;
    b.flag()?;
    let width = b.ue()?.checked_add(1)?.checked_mul(16)?;
    let map_units = b.ue()?.checked_add(1)?;
    let frames_only = b.flag()?;
    if !frames_only {
        b.flag()?;
    }
    let field = if frames_only { 1 } else { 2 };
    let height = map_units.checked_mul(16 * field)?;
    b.flag()?;
    if !b.flag()? {
        return Some((width, height));
    }
    let crop = [b.ue()?, b.ue()?, b.ue()?, b.ue()?];
    let unit_x = if matches!(chroma, 1 | 2) { 2 } else { 1 };
    let unit_y = if chroma == 1 { 2 } else { 1 };
    Some((cropped(width, unit_x, [crop[0], crop[1]])?, cropped(height, unit_y * field, [crop[2], crop[3]])?))
}

fn skip_scaling_list(b: &mut Bits, count: usize) -> Option<()> {
    let mut last = 8;
    for _ in 0..count {
        let next = (last + b.se()?).rem_euclid(256);
        if next == 0 {
            break;
        }
        last = next;
    }
    Some(())
}

fn hevc_size(sps: &[u8]) -> Option<(u32, u32)> {
    let mut b = Bits::new(sps, true);
    b.skip(4)?;
    let sub_layers = b.read(3)? as usize;
    b.skip(1 + 96)?;
    if sub_layers > 0 {
        let mut bits = 0;
        for _ in 0..sub_layers {
            bits += if b.flag()? { 88 } else { 0 };
            bits += if b.flag()? { 8 } else { 0 };
        }
        b.skip((8usize.checked_sub(sub_layers)?) * 2 + bits)?;
    }
    b.ue()?;
    let mut chroma = b.ue()?;
    if chroma == 3 && b.flag()? {
        chroma = 0;
    }
    let width = b.ue()?;
    let height = b.ue()?;
    if !b.flag()? {
        return Some((width, height));
    }
    let crop = [b.ue()?, b.ue()?, b.ue()?, b.ue()?];
    let unit_x = if matches!(chroma, 1 | 2) { 2 } else { 1 };
    let unit_y = if chroma == 1 { 2 } else { 1 };
    Some((cropped(width, unit_x, [crop[0], crop[1]])?, cropped(height, unit_y, [crop[2], crop[3]])?))
}

fn vp8_size(data: &[u8]) -> Option<(u32, u32)> {
    let header = data.get(..10)?;
    if header[0] & 1 != 0 || header[3..6] != [0x9d, 0x01, 0x2a] {
        return None;
    }
    let side = |at: usize| (u16::from_le_bytes([header[at], header[at + 1]]) & 0x3fff) as u32;
    Some((side(6), side(8)))
}

fn vp9_size(data: &[u8]) -> Option<(u32, u32)> {
    let mut b = Bits::new(data, false);
    if b.read(2)? != 2 {
        return None;
    }
    let profile = b.read(1)? | b.read(1)? << 1;
    if profile == 3 {
        b.flag()?;
    }
    let shows_existing = b.flag()?;
    if shows_existing || b.flag()? {
        return None;
    }
    b.skip(2)?;
    if b.read(24)? != 0x498342 {
        return None;
    }
    if profile >= 2 {
        b.flag()?;
    }
    const SRGB: u32 = 7;
    let rgb = b.read(3)? == SRGB;
    b.skip(match (rgb, profile & 1 == 1) {
        (false, false) => 1,
        (false, true) => 4,
        (true, false) => 0,
        (true, true) => 1,
    })?;
    Some((b.read(16)? + 1, b.read(16)? + 1))
}

fn av1_size(data: &[u8]) -> Option<(u32, u32)> {
    // The codec configuration (av1C) has 4 bytes before its units. The first byte of a unit never has the top bit.
    let mut data = if data.first()? & 0x80 != 0 { data.get(4..)? } else { data };
    const SEQUENCE_HEADER: u8 = 1;
    const TEMPORAL_DELIMITER: u8 = 2;
    const METADATA: u8 = 5;
    loop {
        let header = *data.first()?;
        data = &data[if header & 4 != 0 { 2 } else { 1 }.min(data.len())..];
        let mut size = data.len();
        if header & 2 != 0 {
            let mut value = 0usize;
            let mut used = 0;
            loop {
                let byte = *data.get(used)?;
                value |= ((byte & 0x7f) as usize) << (7 * used);
                used += 1;
                if byte & 0x80 == 0 {
                    break;
                }
                if used == 4 {
                    return None;
                }
            }
            data = &data[used..];
            size = value;
        }
        match header >> 3 & 15 {
            SEQUENCE_HEADER => return av1_sequence_size(data.get(..size)?),
            TEMPORAL_DELIMITER | METADATA => data = data.get(size..)?,
            _ => return None,
        }
    }
}

fn av1_sequence_size(data: &[u8]) -> Option<(u32, u32)> {
    let mut b = Bits::new(data, false);
    b.skip(4)?;
    if b.flag()? {
        b.skip(5)?;
    } else {
        let mut delay_bits = None;
        if b.flag()? {
            b.skip(64)?;
            if b.flag()? {
                b.ue()?;
            }
            if b.flag()? {
                delay_bits = Some(b.read(5)? as usize + 1);
                b.skip(42)?;
            }
        }
        let display_delay = b.flag()?;
        for _ in 0..=b.read(5)? {
            b.skip(12)?;
            if b.read(5)? > 7 {
                b.flag()?;
            }
            if let Some(bits) = delay_bits
                && b.flag()?
            {
                b.skip(2 * bits + 1)?;
            }
            if display_delay && b.flag()? {
                b.skip(4)?;
            }
        }
    }
    let width_bits = b.read(4)? as usize + 1;
    let height_bits = b.read(4)? as usize + 1;
    Some((b.read(width_bits)? + 1, b.read(height_bits)? + 1))
}

#[cfg(test)]
mod tests {
    use super::*;

    fn size(format: Format, hex: &str) -> Option<(i32, i32)> {
        let data: Vec<u8> = (0..hex.len()).step_by(2).map(|at| u8::from_str_radix(&hex[at..at + 2], 16).unwrap()).collect();
        video_size(format, &data)
    }

    #[test]
    fn reads_the_size_of_each_format() {
        let hevc = "0000000140010c01ffff01600000030090000003000003005a9598090000000142010101600000030090000003000003005aa006b201e1d7";
        assert_eq!(size(Format::H264, "0000000167640016acd940d83de6f0"), Some((854, 480)));
        assert_eq!(size(Format::Hevc, hevc), Some((854, 480)));
        assert_eq!(size(Format::Vp8, "b0e8009d012a5603e001"), Some((854, 480)));
        assert_eq!(size(Format::Vp9, "a2498342e035501df6"), Some((854, 480)));
        assert_eq!(size(Format::Av1, "12000a0d20000024c6abdf36be48086801"), Some((854, 480)));
        assert_eq!(size(Format::Av1, "810408000a0d20000024c6abdf36be48086801"), Some((854, 480)));
    }

    #[test]
    fn a_packet_without_a_size_gives_none() {
        assert_eq!(size(Format::H264, "00000001419a000000016764"), None);
        assert_eq!(size(Format::H264, "0000000167640016"), None);
        assert_eq!(size(Format::Vp9, "86004000"), None);
        assert_eq!(size(Format::Av1, "12003200"), None);
        assert_eq!(size(Format::Aac, "1210"), None);
        for format in [Format::H264, Format::Hevc, Format::Vp8, Format::Vp9, Format::Av1] {
            assert_eq!(size(format, ""), None);
            assert_eq!(size(format, "000001"), None);
        }
    }
}
