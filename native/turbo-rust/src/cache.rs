use crate::key::CacheKey;
use crate::stats::{StatsInner, TurboStats};
use crate::TurboError;
use std::collections::HashMap;
use std::fs::{self, File, OpenOptions};
use std::io::{self, Read, Seek, SeekFrom, Write};
use std::path::{Path, PathBuf};
use std::sync::atomic::{AtomicU64, Ordering};
use std::sync::{Arc, Mutex, MutexGuard};
use std::time::{Duration, SystemTime, UNIX_EPOCH};

const MAGIC: &[u8; 8] = b"CATURB01";
const HEADER_LEN: u64 = 53;
const LAST_ACCESS_OFFSET: u64 = 25;
const MAX_KEY_BYTES: usize = 4096;
const IO_BUFFER_BYTES: usize = 64 * 1024;
type StoredPayloadMetadata = (u64, u64, u64, u64);

/// The resource class used to keep unrelated content in separate cache namespaces.
#[derive(Clone, Copy, Debug, PartialEq, Eq, Hash, PartialOrd, Ord)]
#[repr(u8)]
pub enum CacheNamespace {
    /// Manga page images.
    MangaImage = 1,
    /// Novel chapter or volume text.
    NovelText = 2,
    /// One HLS media segment, not a playlist or an entire episode.
    AnimeSegment = 3,
    /// Other application resources explicitly approved for caching.
    Generic = 4,
}

impl CacheNamespace {
    pub(crate) fn as_byte(self) -> u8 {
        self as u8
    }

    fn from_byte(value: u8) -> Option<Self> {
        match value {
            1 => Some(Self::MangaImage),
            2 => Some(Self::NovelText),
            3 => Some(Self::AnimeSegment),
            4 => Some(Self::Generic),
            _ => None,
        }
    }
}

/// Explicit cache permission for a resource.
///
/// The default is no caching. Use [`CachePolicy::public_resource`] only after the
/// provider/source policy permits temporary local caching and the resource is
/// not user-specific or otherwise sensitive.
#[derive(Clone, Debug, PartialEq, Eq, Hash)]
pub struct CachePolicy {
    allow_disk_cache: bool,
    allow_request_deduplication: bool,
    ttl: Duration,
}

impl CachePolicy {
    /// Allows disk caching and request coalescing for a public, non-sensitive resource.
    pub fn public_resource(ttl: Duration) -> Self {
        Self {
            allow_disk_cache: true,
            allow_request_deduplication: true,
            ttl,
        }
    }

    /// Allows identical in-flight requests to share one result, without persistent storage.
    pub fn transient_deduplicated() -> Self {
        Self {
            allow_disk_cache: false,
            allow_request_deduplication: true,
            ttl: Duration::ZERO,
        }
    }

    /// Disables both persistent caching and request coalescing.
    pub fn no_store() -> Self {
        Self {
            allow_disk_cache: false,
            allow_request_deduplication: false,
            ttl: Duration::ZERO,
        }
    }

    /// Returns whether disk storage is allowed for this request.
    pub fn permits_disk_cache(&self) -> bool {
        self.allow_disk_cache && !self.ttl.is_zero()
    }

    /// Returns whether matching in-flight requests may share a result.
    pub fn permits_request_deduplication(&self) -> bool {
        self.allow_request_deduplication
    }

    pub(crate) fn ttl(&self) -> Duration {
        self.ttl
    }
}

/// Disk cache capacity limits.
#[derive(Clone, Debug)]
pub struct CacheConfig {
    /// Total payload budget. The default is 1 GiB.
    pub max_bytes: u64,
    /// Maximum payload size for one entry. The default is 256 MiB.
    pub max_entry_bytes: u64,
}

impl Default for CacheConfig {
    fn default() -> Self {
        Self {
            max_bytes: 1024 * 1024 * 1024,
            max_entry_bytes: 256 * 1024 * 1024,
        }
    }
}

impl CacheConfig {
    pub(crate) fn validate(&self) -> Result<(), TurboError> {
        if self.max_bytes == 0 {
            return Err(TurboError::InvalidInput(
                "cache max_bytes must be greater than zero".into(),
            ));
        }
        if self.max_entry_bytes == 0 {
            return Err(TurboError::InvalidInput(
                "cache max_entry_bytes must be greater than zero".into(),
            ));
        }
        if self.max_entry_bytes > self.max_bytes {
            return Err(TurboError::InvalidInput(
                "cache max_entry_bytes must not exceed max_bytes".into(),
            ));
        }
        Ok(())
    }
}

/// Result of attempting to store a resource.
#[derive(Clone, Debug, PartialEq, Eq)]
pub enum CacheWriteOutcome {
    /// The entry was committed to disk.
    Stored {
        /// Number of payload bytes stored.
        bytes: u64,
    },
    /// The request policy did not permit persistent caching, or its TTL was zero.
    SkippedPolicy,
    /// The payload exceeded the configured per-entry or total cache budget.
    SkippedTooLarge {
        /// Number of bytes read before the size limit was reached.
        bytes_seen: u64,
    },
    /// A concurrent clear operation invalidated this write before it was committed.
    SkippedCacheCleared,
}

/// Current disk-cache usage.
#[derive(Clone, Debug, PartialEq, Eq)]
pub struct CacheUsage {
    /// Payload bytes currently accounted for by the index.
    pub used_bytes: u64,
    /// Number of indexed entries.
    pub entries: usize,
    /// Configured payload capacity.
    pub max_bytes: u64,
}

#[derive(Clone, Debug)]
struct CacheEntry {
    key: CacheKey,
    path: PathBuf,
    created_at_ms: u64,
    data_len: u64,
    checksum: u64,
    expires_at_ms: u64,
    last_access_ms: u64,
}

#[derive(Default)]
struct CacheIndex {
    entries: HashMap<String, CacheEntry>,
    used_bytes: u64,
}

struct CacheInner {
    root: PathBuf,
    config: CacheConfig,
    index: Mutex<CacheIndex>,
    stats: Arc<StatsInner>,
    temp_counter: AtomicU64,
    generation: AtomicU64,
}

#[derive(Clone)]
pub(crate) struct CacheStore {
    inner: Arc<CacheInner>,
}

/// Public cache-only facade for future Kotlin/UniFFI adaptation.
///
/// This type is useful when the host application wants to keep HTTP requests
/// and coroutine scheduling in Kotlin while delegating persistent storage to Rust.
#[derive(Clone)]
pub struct TurboCache {
    store: CacheStore,
    stats: Arc<StatsInner>,
}

impl TurboCache {
    /// Opens a persistent cache directory and rebuilds its index.
    pub fn open(root: impl AsRef<Path>, config: CacheConfig) -> Result<Self, TurboError> {
        let stats = Arc::new(StatsInner::default());
        let store = CacheStore::open(root, config, Arc::clone(&stats))?;
        Ok(Self { store, stats })
    }

    /// Reads an entry only when the supplied policy permits persistent caching.
    ///
    /// The caller's current TTL also caps the lifetime of an older stored entry.
    pub fn get(&self, key: &CacheKey, policy: &CachePolicy) -> Result<Option<Vec<u8>>, TurboError> {
        if !policy.permits_disk_cache() {
            return Ok(None);
        }
        match self.store.get(key, policy.ttl()) {
            Ok(value) => Ok(value),
            Err(error) => {
                self.stats.cache_read_errors.fetch_add(1, Ordering::Relaxed);
                let _ = self.store.remove(key);
                Err(error)
            }
        }
    }

    /// Streams a cached resource to `output` without allocating a full-size byte vector.
    ///
    /// If this returns an error after writing bytes, the caller must discard its temporary
    /// output because the cache payload may have failed its integrity check.
    pub fn get_to_writer<W: Write>(
        &self,
        key: &CacheKey,
        policy: &CachePolicy,
        output: &mut W,
    ) -> Result<Option<u64>, TurboError> {
        if !policy.permits_disk_cache() {
            return Ok(None);
        }
        match self.store.copy_to_writer(key, policy.ttl(), output) {
            Ok(value) => Ok(value),
            Err(error @ TurboError::Output(_)) => Err(error),
            Err(error) => {
                self.stats.cache_read_errors.fetch_add(1, Ordering::Relaxed);
                let _ = self.store.remove(key);
                Err(error)
            }
        }
    }

    /// Stores bytes only when the supplied policy permits persistent caching.
    pub fn put(
        &self,
        key: &CacheKey,
        payload: &[u8],
        policy: &CachePolicy,
    ) -> Result<CacheWriteOutcome, TurboError> {
        let generation = self.store.generation();
        self.store
            .put_for_generation(key, payload, policy, generation)
    }

    /// Stores a stream without collecting the entire resource in memory first.
    pub fn put_reader<R: Read>(
        &self,
        key: &CacheKey,
        reader: R,
        policy: &CachePolicy,
    ) -> Result<CacheWriteOutcome, TurboError> {
        let generation = self.store.generation();
        self.store
            .put_reader_for_generation(key, reader, policy, generation)
    }

    /// Stores a file as a cache entry using bounded-memory streaming.
    ///
    /// The caller must pass a file that contains a permitted, non-sensitive resource.
    /// When the cache policy denies persistence, the source file is not opened.
    pub fn put_file(
        &self,
        key: &CacheKey,
        source_path: impl AsRef<Path>,
        policy: &CachePolicy,
    ) -> Result<CacheWriteOutcome, TurboError> {
        let generation = self.store.generation();
        if !policy.permits_disk_cache() {
            return Ok(CacheWriteOutcome::SkippedPolicy);
        }
        let source = File::open(source_path)?;
        let metadata = source.metadata()?;
        if !metadata.is_file() {
            return Err(TurboError::InvalidInput(
                "cache source path must refer to a regular file".into(),
            ));
        }
        if metadata.len() > self.store.inner.config.max_entry_bytes
            || metadata.len() > self.store.inner.config.max_bytes
        {
            return Ok(CacheWriteOutcome::SkippedTooLarge {
                bytes_seen: metadata.len(),
            });
        }
        self.store
            .put_reader_for_generation(key, source, policy, generation)
    }

    /// Writes a verified cache hit to a newly-created staging file.
    ///
    /// The output path must not already exist. On a miss or error, the partial output is
    /// removed. The caller should only publish/rename the staging file after this returns
    /// `Ok(Some(bytes))`; this method never overwrites an existing file.
    pub fn get_to_file(
        &self,
        key: &CacheKey,
        policy: &CachePolicy,
        output_path: impl AsRef<Path>,
    ) -> Result<Option<u64>, TurboError> {
        if !policy.permits_disk_cache() {
            return Ok(None);
        }
        let path = output_path.as_ref();
        let mut output = OpenOptions::new().write(true).create_new(true).open(path)?;
        let copied = match self.get_to_writer(key, policy, &mut output) {
            Ok(value) => value,
            Err(error) => {
                drop(output);
                let _ = fs::remove_file(path);
                return Err(error);
            }
        };
        match copied {
            Some(bytes) => {
                if let Err(error) = output.sync_all() {
                    drop(output);
                    let _ = fs::remove_file(path);
                    return Err(error.into());
                }
                Ok(Some(bytes))
            }
            None => {
                drop(output);
                remove_file_if_exists(path)?;
                Ok(None)
            }
        }
    }

    /// Removes one resource from the cache, if present.
    pub fn invalidate(&self, key: &CacheKey) -> Result<bool, TurboError> {
        self.store.remove(key)
    }

    /// Clears all temporary Turbo cache entries.
    pub fn clear(&self) -> Result<(), TurboError> {
        self.store.clear()
    }

    /// Returns current cache capacity usage.
    pub fn usage(&self) -> CacheUsage {
        self.store.usage()
    }

    /// Returns cache-specific counters.
    pub fn stats(&self) -> TurboStats {
        TurboStats::from_inner(&self.stats, 0, 0)
    }
}

#[derive(Clone, Copy)]
struct DiskHeader {
    namespace: u8,
    created_at_ms: u64,
    expires_at_ms: u64,
    last_access_ms: u64,
    data_len: u64,
    key_len: u32,
    checksum: u64,
}

impl CacheStore {
    pub(crate) fn open(
        root: impl AsRef<Path>,
        config: CacheConfig,
        stats: Arc<StatsInner>,
    ) -> Result<Self, TurboError> {
        config.validate()?;
        let root = root.as_ref().to_path_buf();
        fs::create_dir_all(&root)?;
        let store = Self {
            inner: Arc::new(CacheInner {
                root,
                config,
                index: Mutex::new(CacheIndex::default()),
                stats,
                temp_counter: AtomicU64::new(1),
                generation: AtomicU64::new(0),
            }),
        };
        store.rebuild_index()?;
        Ok(store)
    }

    pub(crate) fn get(
        &self,
        key: &CacheKey,
        max_ttl: Duration,
    ) -> Result<Option<Vec<u8>>, TurboError> {
        let mut payload = Vec::new();
        match self.copy_to_writer(key, max_ttl, &mut payload)? {
            Some(_) => Ok(Some(payload)),
            None => Ok(None),
        }
    }

    pub(crate) fn copy_to_writer<W: Write>(
        &self,
        key: &CacheKey,
        max_ttl: Duration,
        output: &mut W,
    ) -> Result<Option<u64>, TurboError> {
        let id = key.storage_id();
        let (mut file, data_len, expected_checksum) = {
            let mut index = recover_lock(&self.inner.index);
            let Some(entry) = index.entries.get(&id).cloned() else {
                self.inner
                    .stats
                    .cache_misses
                    .fetch_add(1, Ordering::Relaxed);
                return Ok(None);
            };

            if entry.key != *key {
                self.inner
                    .stats
                    .cache_misses
                    .fetch_add(1, Ordering::Relaxed);
                return Ok(None);
            }

            let now = now_ms();
            let ttl_ms = duration_to_ms(max_ttl);
            let policy_expiry = entry.created_at_ms.saturating_add(ttl_ms);
            let effective_expiry = entry.expires_at_ms.min(policy_expiry);
            if effective_expiry <= now {
                remove_entry_locked(&self.inner, &mut index, &id)?;
                self.inner
                    .stats
                    .cache_misses
                    .fetch_add(1, Ordering::Relaxed);
                return Ok(None);
            }

            let mut file = match OpenOptions::new().read(true).write(true).open(&entry.path) {
                Ok(file) => file,
                Err(error) if error.kind() == io::ErrorKind::NotFound => {
                    remove_entry_locked(&self.inner, &mut index, &id)?;
                    self.inner
                        .stats
                        .cache_misses
                        .fetch_add(1, Ordering::Relaxed);
                    return Ok(None);
                }
                Err(error) => return Err(error.into()),
            };

            let accessed_at = now.max(entry.last_access_ms.saturating_add(1));
            file.seek(SeekFrom::Start(LAST_ACCESS_OFFSET))?;
            file.write_all(&accessed_at.to_le_bytes())?;
            file.seek(SeekFrom::Start(
                HEADER_LEN
                    + u64::try_from(key.value().len()).map_err(|_| {
                        TurboError::InvalidInput(
                            "cache key length exceeds the supported file offset".into(),
                        )
                    })?,
            ))?;
            if let Some(current) = index.entries.get_mut(&id) {
                current.last_access_ms = accessed_at;
            }
            (file, entry.data_len, entry.checksum)
        };

        let mut remaining = data_len;
        let mut buffer = [0u8; IO_BUFFER_BYTES];
        let mut checksum = FNV_OFFSET;
        while remaining > 0 {
            let chunk_len = remaining.min(buffer.len() as u64) as usize;
            file.read_exact(&mut buffer[..chunk_len])?;
            checksum = checksum_update(checksum, &buffer[..chunk_len]);
            output
                .write_all(&buffer[..chunk_len])
                .map_err(|error| TurboError::Output(error.to_string()))?;
            remaining -= chunk_len as u64;
        }
        if checksum != expected_checksum {
            return Err(TurboError::Io("cache payload checksum mismatch".into()));
        }

        self.inner.stats.cache_hits.fetch_add(1, Ordering::Relaxed);
        self.inner
            .stats
            .cache_bytes_read
            .fetch_add(data_len, Ordering::Relaxed);
        Ok(Some(data_len))
    }

    pub(crate) fn generation(&self) -> u64 {
        self.inner.generation.load(Ordering::Acquire)
    }

    pub(crate) fn put_for_generation(
        &self,
        key: &CacheKey,
        payload: &[u8],
        policy: &CachePolicy,
        generation: u64,
    ) -> Result<CacheWriteOutcome, TurboError> {
        self.put_reader_for_generation(key, io::Cursor::new(payload), policy, generation)
    }

    pub(crate) fn put_reader_for_generation<R: Read>(
        &self,
        key: &CacheKey,
        mut reader: R,
        policy: &CachePolicy,
        generation: u64,
    ) -> Result<CacheWriteOutcome, TurboError> {
        if !policy.permits_disk_cache() {
            return Ok(CacheWriteOutcome::SkippedPolicy);
        }

        let ttl_ms = duration_to_ms(policy.ttl());
        if ttl_ms == 0 {
            return Ok(CacheWriteOutcome::SkippedPolicy);
        }

        let key_bytes = key.value().as_bytes();
        if key_bytes.len() > MAX_KEY_BYTES {
            return Err(TurboError::InvalidInput(
                "cache key exceeds on-disk format limit".into(),
            ));
        }

        let (temp_path, mut file) = create_temp_file(&self.inner.root, &self.inner.temp_counter)?;
        let initial_created_at_ms = now_ms();
        let mut oversized_bytes = 0u64;
        let temp_result = (|| -> Result<Option<StoredPayloadMetadata>, TurboError> {
            let initial = DiskHeader {
                namespace: key.namespace().as_byte(),
                created_at_ms: initial_created_at_ms,
                expires_at_ms: initial_created_at_ms.saturating_add(ttl_ms).max(1),
                last_access_ms: initial_created_at_ms,
                data_len: 0,
                key_len: key_bytes.len() as u32,
                checksum: FNV_OFFSET,
            };
            write_header(&mut file, initial)?;
            file.write_all(key_bytes)?;

            let mut total = 0u64;
            let mut checksum = FNV_OFFSET;
            let mut buffer = [0u8; IO_BUFFER_BYTES];
            loop {
                let read = match reader.read(&mut buffer) {
                    Ok(read) => read,
                    Err(error) if error.kind() == io::ErrorKind::Interrupted => continue,
                    Err(error) => return Err(error.into()),
                };
                if read == 0 {
                    break;
                }
                total = total.saturating_add(read as u64);
                if total > self.inner.config.max_entry_bytes || total > self.inner.config.max_bytes
                {
                    oversized_bytes = total;
                    return Ok(None);
                }
                checksum = checksum_update(checksum, &buffer[..read]);
                file.write_all(&buffer[..read])?;
            }

            let created_at_ms = now_ms();
            let expires_at_ms = created_at_ms.saturating_add(ttl_ms).max(1);
            file.seek(SeekFrom::Start(0))?;
            write_header(
                &mut file,
                DiskHeader {
                    created_at_ms,
                    expires_at_ms,
                    last_access_ms: created_at_ms,
                    data_len: total,
                    checksum,
                    ..initial
                },
            )?;
            file.write_all(key_bytes)?;
            file.sync_all()?;
            Ok(Some((total, checksum, created_at_ms, expires_at_ms)))
        })();
        drop(file);

        let (data_len, checksum, created_at_ms, expires_at_ms) = match temp_result {
            Ok(Some(value)) => value,
            Ok(None) => {
                remove_file_if_exists(&temp_path)?;
                return Ok(CacheWriteOutcome::SkippedTooLarge {
                    bytes_seen: oversized_bytes,
                });
            }
            Err(error) => {
                let _ = remove_file_if_exists(&temp_path);
                return Err(error);
            }
        };

        let id = key.storage_id();
        let target_path = self.inner.root.join(format!("{id}.ctc"));
        let mut index = recover_lock(&self.inner.index);
        if self.inner.generation.load(Ordering::Acquire) != generation {
            drop(index);
            remove_file_if_exists(&temp_path)?;
            return Ok(CacheWriteOutcome::SkippedCacheCleared);
        }

        if let Err(rename_error) = fs::rename(&temp_path, &target_path) {
            if target_path.exists() {
                if let Err(error) = fs::remove_file(&target_path) {
                    let _ = remove_file_if_exists(&temp_path);
                    return Err(error.into());
                }
                if let Err(error) = fs::rename(&temp_path, &target_path) {
                    if let Some(previous) = index.entries.remove(&id) {
                        index.used_bytes = index.used_bytes.saturating_sub(previous.data_len);
                    }
                    let _ = remove_file_if_exists(&temp_path);
                    return Err(error.into());
                }
            } else {
                let _ = remove_file_if_exists(&temp_path);
                return Err(rename_error.into());
            }
        }

        if let Some(previous) = index.entries.remove(&id) {
            index.used_bytes = index.used_bytes.saturating_sub(previous.data_len);
        }
        index.used_bytes = index.used_bytes.saturating_add(data_len);
        index.entries.insert(
            id.clone(),
            CacheEntry {
                key: key.clone(),
                path: target_path,
                created_at_ms,
                data_len,
                checksum,
                expires_at_ms,
                last_access_ms: created_at_ms,
            },
        );

        if let Err(error) = evict_to_capacity(&self.inner, &mut index, &id) {
            let _ = remove_entry_locked(&self.inner, &mut index, &id);
            return Err(error);
        }
        self.inner
            .stats
            .cache_bytes_written
            .fetch_add(data_len, Ordering::Relaxed);
        Ok(CacheWriteOutcome::Stored { bytes: data_len })
    }

    pub(crate) fn remove(&self, key: &CacheKey) -> Result<bool, TurboError> {
        let id = key.storage_id();
        let mut index = recover_lock(&self.inner.index);
        if index
            .entries
            .get(&id)
            .is_some_and(|entry| entry.key == *key)
        {
            remove_entry_locked(&self.inner, &mut index, &id)?;
            Ok(true)
        } else {
            Ok(false)
        }
    }

    pub(crate) fn clear(&self) -> Result<(), TurboError> {
        let mut index = recover_lock(&self.inner.index);
        self.inner.generation.fetch_add(1, Ordering::AcqRel);
        let ids = index.entries.keys().cloned().collect::<Vec<_>>();
        let mut first_error = None;
        for id in ids {
            let Some(entry) = index.entries.get(&id).cloned() else {
                continue;
            };
            match remove_file_if_exists(&entry.path) {
                Ok(()) => {
                    index.entries.remove(&id);
                    index.used_bytes = index.used_bytes.saturating_sub(entry.data_len);
                }
                Err(error) => {
                    if first_error.is_none() {
                        first_error = Some(error);
                    }
                }
            }
        }
        match first_error {
            Some(error) => Err(error),
            None => Ok(()),
        }
    }

    pub(crate) fn usage(&self) -> CacheUsage {
        let index = recover_lock(&self.inner.index);
        CacheUsage {
            used_bytes: index.used_bytes,
            entries: index.entries.len(),
            max_bytes: self.inner.config.max_bytes,
        }
    }

    fn rebuild_index(&self) -> Result<(), TurboError> {
        let mut index = recover_lock(&self.inner.index);
        for item in fs::read_dir(&self.inner.root)? {
            let item = item?;
            if !item.file_type()?.is_file() {
                continue;
            }
            let path = item.path();
            if item.file_name().to_string_lossy().starts_with(".tmp-") {
                remove_file_if_exists(&path)?;
                continue;
            }
            if path.extension().and_then(|v| v.to_str()) != Some("ctc") {
                continue;
            }

            let parsed = read_entry_metadata(&path);
            let (header, key) = match parsed {
                Ok(value) => value,
                Err(_) => {
                    remove_file_if_exists(&path)?;
                    continue;
                }
            };
            let id = key.storage_id();
            let expected_name = format!("{id}.ctc");
            if path.file_name().and_then(|value| value.to_str()) != Some(expected_name.as_str()) {
                remove_file_if_exists(&path)?;
                continue;
            }
            if (header.expires_at_ms != 0 && header.expires_at_ms <= now_ms())
                || header.data_len > self.inner.config.max_entry_bytes
                || header.data_len > self.inner.config.max_bytes
            {
                remove_file_if_exists(&path)?;
                continue;
            }

            if let Some(previous) = index.entries.insert(
                id,
                CacheEntry {
                    key,
                    path,
                    created_at_ms: header.created_at_ms,
                    data_len: header.data_len,
                    checksum: header.checksum,
                    expires_at_ms: header.expires_at_ms,
                    last_access_ms: header.last_access_ms,
                },
            ) {
                index.used_bytes = index.used_bytes.saturating_sub(previous.data_len);
                remove_file_if_exists(&previous.path)?;
            }
            index.used_bytes = index.used_bytes.saturating_add(header.data_len);
        }
        evict_to_capacity(&self.inner, &mut index, "")?;
        Ok(())
    }
}

fn write_header(file: &mut File, header: DiskHeader) -> Result<(), TurboError> {
    file.write_all(MAGIC)?;
    file.write_all(&[header.namespace])?;
    file.write_all(&header.created_at_ms.to_le_bytes())?;
    file.write_all(&header.expires_at_ms.to_le_bytes())?;
    file.write_all(&header.last_access_ms.to_le_bytes())?;
    file.write_all(&header.data_len.to_le_bytes())?;
    file.write_all(&header.key_len.to_le_bytes())?;
    file.write_all(&header.checksum.to_le_bytes())?;
    Ok(())
}

fn create_temp_file(root: &Path, local_counter: &AtomicU64) -> Result<(PathBuf, File), TurboError> {
    static GLOBAL_COUNTER: AtomicU64 = AtomicU64::new(1);
    for _ in 0..64 {
        let local = local_counter.fetch_add(1, Ordering::Relaxed);
        let global = GLOBAL_COUNTER.fetch_add(1, Ordering::Relaxed);
        let nanos = SystemTime::now()
            .duration_since(UNIX_EPOCH)
            .unwrap_or_default()
            .as_nanos();
        let path = root.join(format!(
            ".tmp-{}-{nanos:x}-{local:x}-{global:x}",
            std::process::id()
        ));
        match OpenOptions::new().write(true).create_new(true).open(&path) {
            Ok(file) => return Ok((path, file)),
            Err(error) if error.kind() == io::ErrorKind::AlreadyExists => continue,
            Err(error) => return Err(error.into()),
        }
    }
    Err(TurboError::Io(
        "could not allocate a unique cache temp file".into(),
    ))
}

fn read_entry_metadata(path: &Path) -> io::Result<(DiskHeader, CacheKey)> {
    let mut file = File::open(path)?;
    let mut magic = [0u8; 8];
    file.read_exact(&mut magic)?;
    if &magic != MAGIC {
        return Err(io::Error::new(
            io::ErrorKind::InvalidData,
            "unknown cache format",
        ));
    }

    let mut namespace = [0u8; 1];
    file.read_exact(&mut namespace)?;
    let namespace = CacheNamespace::from_byte(namespace[0])
        .ok_or_else(|| io::Error::new(io::ErrorKind::InvalidData, "unknown cache namespace"))?;
    let created_at_ms = read_u64(&mut file)?;
    let expires_at_ms = read_u64(&mut file)?;
    let last_access_ms = read_u64(&mut file)?;
    let data_len = read_u64(&mut file)?;
    let key_len = read_u32(&mut file)?;
    let checksum = read_u64(&mut file)?;
    if key_len == 0 || key_len as usize > MAX_KEY_BYTES {
        return Err(io::Error::new(
            io::ErrorKind::InvalidData,
            "invalid cache key length",
        ));
    }

    let expected_len = HEADER_LEN
        .saturating_add(u64::from(key_len))
        .saturating_add(data_len);
    if file.metadata()?.len() != expected_len {
        return Err(io::Error::new(
            io::ErrorKind::InvalidData,
            "cache file length mismatch",
        ));
    }

    let mut key_bytes = vec![0u8; key_len as usize];
    file.read_exact(&mut key_bytes)?;
    let key_value = String::from_utf8(key_bytes)
        .map_err(|_| io::Error::new(io::ErrorKind::InvalidData, "cache key is not UTF-8"))?;
    let key = CacheKey::new(namespace, key_value)
        .map_err(|_| io::Error::new(io::ErrorKind::InvalidData, "invalid stored cache key"))?;

    Ok((
        DiskHeader {
            namespace: namespace.as_byte(),
            created_at_ms,
            expires_at_ms,
            last_access_ms,
            data_len,
            key_len,
            checksum,
        },
        key,
    ))
}

fn read_u64(reader: &mut impl Read) -> io::Result<u64> {
    let mut bytes = [0u8; 8];
    reader.read_exact(&mut bytes)?;
    Ok(u64::from_le_bytes(bytes))
}

fn read_u32(reader: &mut impl Read) -> io::Result<u32> {
    let mut bytes = [0u8; 4];
    reader.read_exact(&mut bytes)?;
    Ok(u32::from_le_bytes(bytes))
}

fn remove_entry_locked(
    _inner: &CacheInner,
    index: &mut CacheIndex,
    id: &str,
) -> Result<bool, TurboError> {
    let Some(entry) = index.entries.get(id).cloned() else {
        return Ok(false);
    };
    remove_file_if_exists(&entry.path)?;
    index.entries.remove(id);
    index.used_bytes = index.used_bytes.saturating_sub(entry.data_len);
    Ok(true)
}

fn evict_to_capacity(
    inner: &CacheInner,
    index: &mut CacheIndex,
    protected_id: &str,
) -> Result<(), TurboError> {
    while index.used_bytes > inner.config.max_bytes {
        let oldest = index
            .entries
            .iter()
            .filter(|(id, _)| id.as_str() != protected_id)
            .min_by_key(|(id, entry)| (entry.last_access_ms, id.as_str().to_owned()))
            .map(|(id, _)| id.to_owned());
        let Some(oldest) = oldest else {
            break;
        };
        let Some(entry) = index.entries.get(&oldest).cloned() else {
            continue;
        };
        remove_file_if_exists(&entry.path)?;
        index.entries.remove(&oldest);
        index.used_bytes = index.used_bytes.saturating_sub(entry.data_len);
        inner.stats.evictions.fetch_add(1, Ordering::Relaxed);
    }
    Ok(())
}

fn remove_file_if_exists(path: &Path) -> Result<(), TurboError> {
    match fs::remove_file(path) {
        Ok(()) => Ok(()),
        Err(error) if error.kind() == io::ErrorKind::NotFound => Ok(()),
        Err(error) => Err(error.into()),
    }
}

const FNV_OFFSET: u64 = 0xcbf29ce484222325;
const FNV_PRIME: u64 = 0x00000100000001b3;

fn checksum_update(mut checksum: u64, bytes: &[u8]) -> u64 {
    for byte in bytes {
        checksum ^= u64::from(*byte);
        checksum = checksum.wrapping_mul(FNV_PRIME);
    }
    checksum
}

fn duration_to_ms(duration: Duration) -> u64 {
    if duration.is_zero() {
        return 0;
    }
    duration.as_millis().clamp(1, u128::from(u64::MAX)) as u64
}

fn now_ms() -> u64 {
    SystemTime::now()
        .duration_since(UNIX_EPOCH)
        .unwrap_or_default()
        .as_millis()
        .min(u128::from(u64::MAX)) as u64
}

fn recover_lock<T>(mutex: &Mutex<T>) -> MutexGuard<'_, T> {
    mutex
        .lock()
        .unwrap_or_else(|poisoned| poisoned.into_inner())
}

#[cfg(test)]
mod tests {
    use super::*;
    use std::sync::{Arc, Barrier};
    use std::thread;

    struct TempDirectory(PathBuf);

    impl TempDirectory {
        fn new() -> Self {
            static NEXT: AtomicU64 = AtomicU64::new(1);
            let id = NEXT.fetch_add(1, Ordering::Relaxed);
            let path = std::env::temp_dir().join(format!(
                "copyacgn-turbo-cache-test-{}-{id}",
                std::process::id()
            ));
            fs::create_dir_all(&path).expect("create test directory");
            Self(path)
        }
    }

    impl Drop for TempDirectory {
        fn drop(&mut self) {
            let _ = fs::remove_dir_all(&self.0);
        }
    }

    struct FailingWriter;

    impl Write for FailingWriter {
        fn write(&mut self, _buffer: &[u8]) -> io::Result<usize> {
            Err(io::Error::new(
                io::ErrorKind::BrokenPipe,
                "simulated output failure",
            ))
        }

        fn flush(&mut self) -> io::Result<()> {
            Ok(())
        }
    }

    struct PausingReader {
        first_read: Arc<Barrier>,
        resume: Arc<Barrier>,
        sent_first_byte: bool,
    }

    impl Read for PausingReader {
        fn read(&mut self, buffer: &mut [u8]) -> io::Result<usize> {
            if !self.sent_first_byte {
                self.sent_first_byte = true;
                buffer[0] = b'x';
                self.first_read.wait();
                return Ok(1);
            }
            self.resume.wait();
            Ok(0)
        }
    }

    #[test]
    fn cache_can_stream_a_hit_to_a_writer() {
        let directory = TempDirectory::new();
        let cache = TurboCache::open(&directory.0, CacheConfig::default()).expect("open cache");
        let key = CacheKey::new(CacheNamespace::AnimeSegment, "provider:episode:segment-1")
            .expect("valid key");
        let policy = CachePolicy::public_resource(Duration::from_secs(60));
        cache
            .put(&key, b"segment-bytes", &policy)
            .expect("store segment");

        let mut output = Vec::new();
        let copied = cache
            .get_to_writer(&key, &policy, &mut output)
            .expect("stream cache hit")
            .expect("cache entry exists");
        assert_eq!(copied, 13);
        assert_eq!(&output, b"segment-bytes");
    }

    #[test]
    fn clear_prevents_a_write_started_before_clear_from_committing_afterward() {
        let directory = TempDirectory::new();
        let cache = TurboCache::open(&directory.0, CacheConfig::default()).expect("open cache");
        let worker_cache = cache.clone();
        let first_read = Arc::new(Barrier::new(2));
        let resume = Arc::new(Barrier::new(2));
        let reader = PausingReader {
            first_read: Arc::clone(&first_read),
            resume: Arc::clone(&resume),
            sent_first_byte: false,
        };
        let worker = thread::spawn(move || {
            let key = CacheKey::new(CacheNamespace::MangaImage, "provider:comic:page-1")
                .expect("valid key");
            worker_cache.put_reader(
                &key,
                reader,
                &CachePolicy::public_resource(Duration::from_secs(60)),
            )
        });

        first_read.wait();
        cache.clear().expect("clear while write is pending");
        resume.wait();
        let outcome = worker
            .join()
            .expect("join writer")
            .expect("writer completes");
        assert_eq!(outcome, CacheWriteOutcome::SkippedCacheCleared);
        assert_eq!(cache.usage().entries, 0);
        assert_eq!(cache.usage().used_bytes, 0);
        assert_eq!(
            fs::read_dir(&directory.0)
                .expect("read cache directory")
                .filter_map(Result::ok)
                .filter(
                    |entry| entry.path().extension().and_then(|value| value.to_str())
                        == Some("ctc")
                )
                .count(),
            0
        );
    }

    #[test]
    fn file_backed_cache_round_trip_uses_streaming_apis() {
        let directory = TempDirectory::new();
        let cache = TurboCache::open(&directory.0, CacheConfig::default()).expect("open cache");
        let key = CacheKey::new(
            CacheNamespace::AnimeSegment,
            "provider:episode:segment-file",
        )
        .expect("valid key");
        let policy = CachePolicy::public_resource(Duration::from_secs(60));
        let source_path = directory.0.join("source-segment.ts");
        let output_path = directory.0.join("staged-segment.ts");
        fs::write(&source_path, b"streamed-hls-segment").expect("write source segment");

        let stored = cache
            .put_file(&key, &source_path, &policy)
            .expect("store file-backed resource");
        assert_eq!(stored, CacheWriteOutcome::Stored { bytes: 20 });

        let copied = cache
            .get_to_file(&key, &policy, &output_path)
            .expect("write cache hit to staging file");
        assert_eq!(copied, Some(20));
        assert_eq!(
            fs::read(&output_path).expect("read staged segment"),
            b"streamed-hls-segment"
        );
    }

    #[test]
    fn put_file_rejects_an_oversized_file_before_streaming_it() {
        let directory = TempDirectory::new();
        let cache = TurboCache::open(
            &directory.0,
            CacheConfig {
                max_bytes: 8,
                max_entry_bytes: 8,
            },
        )
        .expect("open small cache");
        let key = CacheKey::new(CacheNamespace::AnimeSegment, "provider:episode:too-large")
            .expect("valid key");
        let source_path = directory.0.join("oversized-segment.ts");
        fs::write(&source_path, b"0123456789").expect("write oversized source");

        let outcome = cache
            .put_file(
                &key,
                &source_path,
                &CachePolicy::public_resource(Duration::from_secs(60)),
            )
            .expect("oversized file is skipped, not fatal");
        assert_eq!(
            outcome,
            CacheWriteOutcome::SkippedTooLarge { bytes_seen: 10 }
        );
        assert_eq!(cache.usage().entries, 0);
    }

    #[test]
    fn cache_miss_removes_the_newly_created_staging_file() {
        let directory = TempDirectory::new();
        let cache = TurboCache::open(&directory.0, CacheConfig::default()).expect("open cache");
        let key = CacheKey::new(CacheNamespace::MangaImage, "missing:page-key").expect("valid key");
        let output_path = directory.0.join("must-not-remain.tmp");
        let policy = CachePolicy::public_resource(Duration::from_secs(60));

        let copied = cache
            .get_to_file(&key, &policy, &output_path)
            .expect("cache miss is not an error");
        assert_eq!(copied, None);
        assert!(!output_path.exists());
    }

    #[test]
    fn an_output_sink_failure_does_not_evict_a_valid_cache_entry() {
        let directory = TempDirectory::new();
        let cache = TurboCache::open(&directory.0, CacheConfig::default()).expect("open cache");
        let key =
            CacheKey::new(CacheNamespace::NovelText, "provider:novel:volume-7").expect("valid key");
        let policy = CachePolicy::public_resource(Duration::from_secs(60));
        cache
            .put(&key, b"chapter text", &policy)
            .expect("store text");

        let mut output = FailingWriter;
        let error = cache
            .get_to_writer(&key, &policy, &mut output)
            .expect_err("failing output sink should be reported");
        assert!(matches!(error, TurboError::Output(_)));
        assert_eq!(cache.usage().entries, 1);

        let cached = cache.get(&key, &policy).expect("read intact cache entry");
        assert_eq!(cached.as_deref(), Some(&b"chapter text"[..]));
    }
}
