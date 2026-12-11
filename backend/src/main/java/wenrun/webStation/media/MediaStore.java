package wenrun.webStation.media;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.nio.file.StandardOpenOption;
import java.nio.file.attribute.BasicFileAttributes;
import java.time.Instant;
import java.util.Set;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

@Component
class MediaStore {
    private static final Logger log = LoggerFactory.getLogger(MediaStore.class);
    private final Path root;
    private final Path media;

    MediaStore(@Value("${webstation.storage.root}") String root) {
        this.root = Path.of(root).toAbsolutePath().normalize();
        media = this.root.resolve("media");
    }

    void write(String id, byte[] bytes) throws IOException {
        var path = file(id);
        if (!Files.isDirectory(root)) throw new IOException("媒体数据卷不可用。");
        makeDirectory(media);
        makeDirectory(path.getParent());
        // 写入同目录临时文件，再以原子重命名发布完整 PNG；不使用用户提供的文件名。
        var temporary = Files.createTempFile(path.getParent(), "upload-", ".tmp");
        try {
            Files.write(temporary, bytes, StandardOpenOption.TRUNCATE_EXISTING);
            Files.move(temporary, path, StandardCopyOption.ATOMIC_MOVE);
        } finally {
            Files.deleteIfExists(temporary);
        }
    }

    boolean available(MediaAssetMapper.Asset asset) {
        var path = file(asset.id());
        if (!directoryReady(path.getParent())) return false;
        try {
            var attributes = Files.readAttributes(path, BasicFileAttributes.class, LinkOption.NOFOLLOW_LINKS);
            return attributes.isRegularFile() && attributes.size() == asset.sizeBytes();
        } catch (IOException unavailable) {
            return false;
        }
    }

    byte[] read(MediaAssetMapper.Asset asset) {
        if (!available(asset) || asset.sizeBytes() < 1 || asset.sizeBytes() > ImageSanitizer.MAX_PNG_BYTES) return null;
        try (var input = Files.newInputStream(file(asset.id()), StandardOpenOption.READ, LinkOption.NOFOLLOW_LINKS)) {
            byte[] bytes = input.readNBytes(asset.sizeBytes() + 1);
            return bytes.length == asset.sizeBytes() ? bytes : null;
        } catch (IOException unavailable) {
            return null;
        }
    }

    void remove(String id) {
        var path = file(id);
        if (directoryReady(path.getParent())) delete(path);
    }

    void reapOrphans(String bucket, Set<String> registered, Instant olderThan) throws IOException {
        var directory = media.resolve(bucket);
        if (!directoryReady(directory)) return;
        int removed = 0;
        try (var stream = Files.newDirectoryStream(directory)) {
            for (var path : stream) {
                String name = path.getFileName().toString();
                String id = name.endsWith(".png") ? name.substring(0, name.length() - 4) : null;
                boolean orphan = MediaPaths.validId(id) && id.startsWith(bucket) && !registered.contains(id);
                if (!orphan && !name.matches("upload-[0-9]+\\.tmp")) continue;
                var attributes = Files.readAttributes(path, BasicFileAttributes.class, LinkOption.NOFOLLOW_LINKS);
                if (!attributes.isRegularFile() || !attributes.lastModifiedTime().toInstant().isBefore(olderThan)) continue;
                delete(path);
                if (++removed == 32) break;
            }
        }
    }

    private Path file(String id) {
        if (!MediaPaths.validId(id)) throw new IllegalArgumentException("无效的媒体标识。");
        return media.resolve(id.substring(0, 1)).resolve(id + ".png");
    }

    private boolean directoryReady(Path path) {
        return Files.isDirectory(media, LinkOption.NOFOLLOW_LINKS) && Files.isDirectory(path, LinkOption.NOFOLLOW_LINKS);
    }

    private static void makeDirectory(Path directory) throws IOException {
        try { Files.createDirectory(directory); } catch (java.nio.file.FileAlreadyExistsException exists) {
            if (!Files.isDirectory(directory, LinkOption.NOFOLLOW_LINKS)) throw exists;
        }
    }

    private static void delete(Path path) {
        try { Files.deleteIfExists(path); } catch (IOException failure) {
            log.warn("暂未能回收本地媒体文件（{}）。", failure.getClass().getSimpleName());
        }
    }
}
