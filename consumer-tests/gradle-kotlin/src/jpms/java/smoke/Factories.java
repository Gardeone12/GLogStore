package smoke;

import java.nio.file.Path;
import ru.glog.Glog;
import ru.glog.GlogProvider;
import ru.glog.core.LogStoreOptions;

public class Factories {
    // Both factories declare the SPI interface as their return type.
    public static class First {
        public static GlogProvider provider() {
            return (directory, name, options) -> { throw new AssertionError("First provider was selected"); };
        }
    }

    public static class Second {
        public static GlogProvider provider() {
            return (directory, name, options) -> { throw new AssertionError("Second provider was selected"); };
        }
    }

    public static void main(String[] args) {
        try {
            Glog.open(Path.of(System.getenv("GLOG_TEST_DIR")), "conflict", new LogStoreOptions());
        } catch (IllegalStateException expected) {
            if (!expected.getMessage().contains("Multiple Glog file providers")) throw expected;
            return;
        }
        throw new AssertionError("Expected a provider conflict");
    }
}
