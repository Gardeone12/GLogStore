import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import ru.garde.logstore.javaapi.JavaGardeLogStore;

public class MavenSmoke {
    public static void main(String[] args) {
        try (var store = JavaGardeLogStore.open(Path.of(System.getenv("GLOGSTORE_TEST_DIR")), "roundtrip")) {
            long id = store.appendText("hello");
            byte[] payload = store.findById(id).orElseThrow().getPayload();
            if (!"hello".equals(new String(payload, StandardCharsets.UTF_8))) throw new AssertionError("Payload mismatch");
        }
    }
}
