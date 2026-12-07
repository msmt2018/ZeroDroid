#![forbid(unsafe_code)]

use core::fmt;

const SPARSE_MAGIC: u32 = 0xed26_3ffa;
const SPARSE_HEADER_MIN: usize = 28;
const CHUNK_HEADER_MIN: usize = 12;
const MAX_HEADER_BYTES: usize = 4096;

#[derive(Debug, Clone, Copy, PartialEq, Eq)]
pub enum ParseError {
    Truncated,
    BadMagic,
    UnsupportedMajorVersion,
    InvalidHeaderSize,
    InvalidChunkHeaderSize,
    InvalidBlockSize,
    InvalidBlockCount,
    ArithmeticOverflow,
}

impl fmt::Display for ParseError {
    fn fmt(&self, f: &mut fmt::Formatter<'_>) -> fmt::Result {
        write!(f, "{self:?}")
    }
}

impl std::error::Error for ParseError {}

#[derive(Debug, Clone, Copy, PartialEq, Eq)]
pub struct SparseHeader {
    pub major_version: u16,
    pub minor_version: u16,
    pub file_header_size: u16,
    pub chunk_header_size: u16,
    pub block_size: u32,
    pub total_blocks: u32,
    pub total_chunks: u32,
    pub checksum: u32,
}

fn u16le(bytes: &[u8], offset: usize) -> Result<u16, ParseError> {
    let value = bytes.get(offset..offset + 2).ok_or(ParseError::Truncated)?;
    Ok(u16::from_le_bytes([value[0], value[1]]))
}

fn u32le(bytes: &[u8], offset: usize) -> Result<u32, ParseError> {
    let value = bytes.get(offset..offset + 4).ok_or(ParseError::Truncated)?;
    Ok(u32::from_le_bytes([value[0], value[1], value[2], value[3]]))
}

/// Parse only the fixed Android sparse-image header. No allocation is performed.
pub fn parse_sparse_header(input: &[u8]) -> Result<SparseHeader, ParseError> {
    if input.len() < SPARSE_HEADER_MIN {
        return Err(ParseError::Truncated);
    }
    if u32le(input, 0)? != SPARSE_MAGIC {
        return Err(ParseError::BadMagic);
    }

    let major_version = u16le(input, 4)?;
    let minor_version = u16le(input, 6)?;
    let file_header_size = u16le(input, 8)?;
    let chunk_header_size = u16le(input, 10)?;
    let block_size = u32le(input, 12)?;
    let total_blocks = u32le(input, 16)?;
    let total_chunks = u32le(input, 20)?;
    let checksum = u32le(input, 24)?;

    if major_version != 1 {
        return Err(ParseError::UnsupportedMajorVersion);
    }
    let file_size = usize::from(file_header_size);
    if !(SPARSE_HEADER_MIN..=MAX_HEADER_BYTES).contains(&file_size) || file_size > input.len() {
        return Err(ParseError::InvalidHeaderSize);
    }
    if usize::from(chunk_header_size) < CHUNK_HEADER_MIN
        || usize::from(chunk_header_size) > MAX_HEADER_BYTES
    {
        return Err(ParseError::InvalidChunkHeaderSize);
    }
    if block_size < 4 || !block_size.is_power_of_two() {
        return Err(ParseError::InvalidBlockSize);
    }
    if total_blocks == 0 || total_chunks == 0 {
        return Err(ParseError::InvalidBlockCount);
    }
    u64::from(total_blocks)
        .checked_mul(u64::from(block_size))
        .ok_or(ParseError::ArithmeticOverflow)?;

    Ok(SparseHeader {
        major_version,
        minor_version,
        file_header_size,
        chunk_header_size,
        block_size,
        total_blocks,
        total_chunks,
        checksum,
    })
}

#[cfg(test)]
mod tests {
    use super::*;

    fn header() -> [u8; 28] {
        let mut bytes = [0u8; 28];
        bytes[0..4].copy_from_slice(&SPARSE_MAGIC.to_le_bytes());
        bytes[4..6].copy_from_slice(&1u16.to_le_bytes());
        bytes[6..8].copy_from_slice(&0u16.to_le_bytes());
        bytes[8..10].copy_from_slice(&28u16.to_le_bytes());
        bytes[10..12].copy_from_slice(&12u16.to_le_bytes());
        bytes[12..16].copy_from_slice(&4096u32.to_le_bytes());
        bytes[16..20].copy_from_slice(&1024u32.to_le_bytes());
        bytes[20..24].copy_from_slice(&3u32.to_le_bytes());
        bytes
    }

    #[test]
    fn parses_valid_header() {
        let parsed = parse_sparse_header(&header()).unwrap();
        assert_eq!(parsed.block_size, 4096);
        assert_eq!(parsed.total_blocks, 1024);
    }

    #[test]
    fn rejects_truncated_input() {
        assert_eq!(parse_sparse_header(&[0; 12]), Err(ParseError::Truncated));
    }

    #[test]
    fn rejects_bad_magic() {
        let mut bytes = header();
        bytes[0] = 0;
        assert_eq!(parse_sparse_header(&bytes), Err(ParseError::BadMagic));
    }

    #[test]
    fn rejects_zero_chunks() {
        let mut bytes = header();
        bytes[20..24].copy_from_slice(&0u32.to_le_bytes());
        assert_eq!(parse_sparse_header(&bytes), Err(ParseError::InvalidBlockCount));
    }
}
