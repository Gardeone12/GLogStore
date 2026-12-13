#include <glog/glog.h>

int main(int argc, char **argv) {
    glog_reader *reader = NULL;
    if (argc != 2 || glog_open(argv[1], &reader) != GLOG_OK) return 1;
    int success = glog_record_count(reader) == 2;
    glog_close(reader);
    return success ? 0 : 1;
}
