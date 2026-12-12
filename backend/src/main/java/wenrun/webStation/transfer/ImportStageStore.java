package wenrun.webStation.transfer;

import java.io.IOException;
import java.nio.file.FileAlreadyExistsException;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.nio.file.StandardOpenOption;
import java.time.Instant;
import java.util.HashSet;
import java.util.List;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;
import wenrun.webStation.media.MediaPaths;

@Component
class ImportStageStore {
    private static final Logger log = LoggerFactory.getLogger(ImportStageStore.class);
    private final Path root;
    private final Path directory;

    ImportStageStore(@Value("${webstation.storage.root}") String root) {
        this.root = Path.of(root).toAbsolutePath().normalize();
        directory = this.root.resolve("imports");
    }

    void write(String id, byte[] data) throws IOException {
        if (!Files.isDirectory(root)) throw new IOException("暂存数据卷不可用。");
        try { Files.createDirectory(directory); }
        catch (FileAlreadyExistsException exists) { if (!ready()) throw exists; }
        var temp = Files.createTempFile(directory, "preview-", ".tmp");
        try {
            Files.write(temp, data, StandardOpenOption.TRUNCATE_EXISTING);
            Files.move(temp, path(id), StandardCopyOption.ATOMIC_MOVE);
        } finally { removeFile(temp); }
    }

    byte[] read(String id, int expected) throws IOException {
        if (expected < 1 || expected > WorkspaceBackupCodec.MAX_FILE_BYTES || !ready()) return null;
        var file = path(id);
        if (!Files.isRegularFile(file, LinkOption.NOFOLLOW_LINKS)) return null;
        try (var in = Files.newInputStream(file, StandardOpenOption.READ, LinkOption.NOFOLLOW_LINKS)) {
            byte[] bytes = in.readNBytes(expected + 1);
            return bytes.length == expected ? bytes : null;
        }
    }

    void remove(String id) { if (ready()) removeFile(path(id)); }

    void sweep(List<String> active, Instant oldest) throws IOException {
        if (!ready()) return;
        var ids = new HashSet<>(active);
        int removed = 0;
        try (var paths = Files.newDirectoryStream(directory)) {
            for (var file : paths) {
                String name = file.getFileName().toString();
                String id = name.endsWith(".json") ? name.substring(0, name.length() - 5) : null;
                if (!(MediaPaths.validId(id) && !ids.contains(id)) && !name.matches("preview-[0-9]+\\.tmp")) continue;
                if (Files.isRegularFile(file, LinkOption.NOFOLLOW_LINKS)
                        && Files.getLastModifiedTime(file, LinkOption.NOFOLLOW_LINKS).toInstant().isBefore(oldest)) {
                    removeFile(file);
                    if (++removed == 32) break;
                }
            }
        }
    }

    private boolean ready() { return Files.isDirectory(directory, LinkOption.NOFOLLOW_LINKS); }
    private Path path(String id) {
        if (!MediaPaths.validId(id)) throw new IllegalArgumentException("预检单标识无效。");
        return directory.resolve(id + ".json");
    }

    private static void removeFile(Path file) {
        try { Files.deleteIfExists(file); }
        catch (IOException failure) { log.warn("暂未能回收备份暂存文件（{}）。", failure.getClass().getSimpleName()); }
    }
}
