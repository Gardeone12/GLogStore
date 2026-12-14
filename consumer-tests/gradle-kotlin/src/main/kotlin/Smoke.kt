import ru.glog.Glog
import java.nio.file.Path

fun main() {
    Glog.open(Path.of(System.getenv("GLOG_TEST_DIR"))).use { store ->
        val id = store.appendText(text = "hello")
        check(store.readById(id)?.payload?.decodeToString() == "hello")
    }
}
