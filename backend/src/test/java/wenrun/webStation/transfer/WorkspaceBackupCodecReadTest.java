package wenrun.webStation.transfer;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.io.InputStream;
import org.junit.jupiter.api.Test;
import wenrun.webStation.http.RequestFailure;

class WorkspaceBackupCodecReadTest {
    @Test
    void rejectsOversizedLengthBeforeReadingTheBody() {
        var unread = new InputStream() {
            @Override public int read() { throw new AssertionError("Body must not be read"); }
        };
        assertThatThrownBy(() -> WorkspaceBackupCodec.receive(WorkspaceBackupCodec.MAX_FILE_BYTES + 1L, unread))
                .isInstanceOfSatisfying(RequestFailure.class, failure -> assertThat(failure.code()).isEqualTo("BACKUP_TOO_LARGE"));
    }

    @Test
    void stopsAtTheLimitEvenWithoutADeclaredLength() {
        var stream = new InputStream() {
            @Override public int read() { throw new AssertionError("Reader should be bounded"); }
            @Override public byte[] readNBytes(int length) {
                assertThat(length).isEqualTo(WorkspaceBackupCodec.MAX_FILE_BYTES + 1);
                return new byte[length];
            }
        };
        assertThatThrownBy(() -> WorkspaceBackupCodec.receive(-1, stream))
                .isInstanceOfSatisfying(RequestFailure.class, failure -> assertThat(failure.status().value()).isEqualTo(413));
    }
}
