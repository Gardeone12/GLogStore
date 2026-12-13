#include <gardelogstore/garde_log.h>

int main(int argc, char **argv) {
    garde_log_reader *reader = NULL;
    if (argc != 2 || garde_log_open(argv[1], &reader) != GARDE_LOG_OK) return 1;
    int success = garde_log_record_count(reader) == 2;
    garde_log_close(reader);
    return success ? 0 : 1;
}
