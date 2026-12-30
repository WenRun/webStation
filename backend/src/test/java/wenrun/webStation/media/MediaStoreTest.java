package wenrun.webStation.media;

import static org.assertj.core.api.Assertions.assertThat;

import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.FileTime;
import java.time.Instant;
import java.util.Set;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class MediaStoreTest {
    @TempDir Path root;
    private static final String LIVE = "a1234567-2345-3456-4567-567890123456";
    private static final String ORPHAN = "a9876543-2345-3456-4567-567890123456";

    @Test
    void keepsReferencedAndRecentFilesAndReapsOnlyManagedNames() throws Exception {
        var store = new MediaStore(root.toString());
        byte[] bytes = {3, 4, 5};
        store.write(LIVE, bytes);
        store.write(ORPHAN, bytes);
        Path directory = root.resolve("media/a");
        Path live = directory.resolve(LIVE + ".png"), orphan = directory.resolve(ORPHAN + ".png");
        Path tmp = Files.write(directory.resolve("upload-123.tmp"), bytes);
        Path unrelated = Files.write(directory.resolve("operator-file.txt"), bytes);
        Instant cutoff = Instant.now().minusSeconds(60);
        Files.setLastModifiedTime(live, FileTime.from(cutoff.minusSeconds(20)));
        Files.setLastModifiedTime(orphan, FileTime.from(cutoff.minusSeconds(20)));
        Files.setLastModifiedTime(unrelated, FileTime.from(cutoff.minusSeconds(20)));
        store.reapOrphans("a", Set.of(LIVE), cutoff);
        assertThat(live).exists();
        assertThat(orphan).doesNotExist();
        assertThat(tmp).exists();
        assertThat(unrelated).exists();
        assertThat(store.read(new MediaAssetMapper.Asset(LIVE, "test", "avatar", bytes.length, 1, 1, null, null, null))).isEqualTo(bytes);
    }

    @Test
    void doesNotReadSubstitutedSymbolicLinksOrUnexpectedSizes() throws Exception {
        var store = new MediaStore(root.toString());
        byte[] bytes = {3, 4, 5};
        store.write(LIVE, bytes);
        assertThat(store.read(new MediaAssetMapper.Asset(LIVE, "test", "avatar", 4, 1, 1, null, null, null))).isNull();
        Path live = root.resolve("media/a").resolve(LIVE + ".png");
        Path ordinary = Files.write(root.resolve("not-managed.txt"), bytes);
        Files.delete(live);
        Files.createSymbolicLink(live, ordinary);
        assertThat(store.read(new MediaAssetMapper.Asset(LIVE, "test", "avatar", 3, 1, 1, null, null, null))).isNull();
    }
}
