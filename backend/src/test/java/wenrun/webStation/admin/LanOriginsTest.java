package wenrun.webStation.admin;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import wenrun.webStation.http.RequestFailure;
import java.util.Collections;
import java.util.List;
import org.junit.jupiter.api.Test;

class LanOriginsTest {
    @Test
    void canonicalizesOnlyOriginsAndPreservesDistinctPorts() {
        assertThat(LanOrigins.normalize(List.of(" HTTPS://NAS.Example:443/ ", "https://nas.example", "http://nas.example:18080",
                "http://127.0.0.1:80", "http://[2001:0DB8:0:0:0:0:0:1]:8080/", "https://[::FFFF:192.0.2.1]")))
                .containsExactly("https://nas.example", "http://nas.example:18080", "http://127.0.0.1", "http://[2001:db8::1]:8080",
                        "https://[::ffff:c000:201]");
        assertThat(LanOrigins.normalize(List.of())).isEmpty();
    }

    @Test
    void rejectsPathsCredentialsAmbiguousAddressesAndInvalidPorts() {
        for (String input : List.of("https://nas.example/sub", "http://nas.example/?q=value", "http://nas.example/#x",
                "http://user:nothing@nas.example", "ftp://nas.example", "nas.example", "http://nas.example:",
                "http://nas.example:0", "http://nas.example:70000", "http://127.1", "http://0x7f000001",
                "http://127.0.0.001", "http://[fe80::1%25en0]")) {
            assertThatThrownBy(() -> LanOrigins.normalize(List.of(input)))
                    .isInstanceOfSatisfying(RequestFailure.class, failure -> assertThat(failure.code()).isEqualTo("INVALID_LAN_ORIGIN"));
        }
    }

    @Test
    void limitsOriginCountEvenWhenValuesAreRepeated() {
        assertThatThrownBy(() -> LanOrigins.normalize(Collections.nCopies(25, "https://nas.example")))
                .isInstanceOfSatisfying(RequestFailure.class, failure -> assertThat(failure.code()).isEqualTo("INVALID_LAN_ORIGIN"));
    }
}
