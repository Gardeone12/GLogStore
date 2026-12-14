import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.Arrays;
import ru.glog.Glog;
import ru.glog.core.LogStoreOptions;

public class RelocatedSmoke {
    public static void main(String[] args) {
        Thread.currentThread().setContextClassLoader(ClassLoader.getPlatformClassLoader());
        if (!Glog.class.getName().startsWith("shaded.glog.")) {
            throw new AssertionError("Expected a relocated Glog class");
        }
        Path directory = Path.of(System.getenv("GLOG_TEST_DIR"));
        try (var store = Glog.open(directory, "roundtrip", new LogStoreOptions())) {
            byte[] hello = "hello".getBytes(StandardCharsets.UTF_8);
            long id = store.append(1, hello, 0L, 0);
            if (!Arrays.equals(hello, store.readById(id).getPayload())) throw new AssertionError("Payload mismatch");
        }
    }
}
