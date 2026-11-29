#include <sys/resource.h>
#include <fcntl.h>
#include <pthread.h>
#include <stdio.h>
#include <unistd.h>
#ifdef __ANDROID__
#include <signal.h>
#include <sys/prctl.h>
extern "C" {
#include <libavcodec/version.h>
#include <libavformat/avformat.h>
#include <libavcodec/avcodec.h>
#include <libswscale/swscale.h>
}
#endif

extern "C" int comskip_main(int, char **);
// Comskip's own counters: frames decoded so far and the video's frame rate.
extern "C" long frame_count;
extern "C" double fps;

// Small files in the private working directory the app reads: who we are, and how far along.
static void publish(const char *name, const char *text, int length) {
    char temp[32];
    snprintf(temp, sizeof temp, "%s.tmp", name);
    int fd = open(temp, O_WRONLY | O_CREAT | O_TRUNC | O_CLOEXEC, 0600);
    if (fd < 0) return;
    bool written = write(fd, text, length) == length;
    close(fd);
    if (written) rename(temp, name);
}

static void *report_progress(void *) {
    char line[64];
    for (;;) {
        sleep(1);
        double rate;
        __atomic_load(&fps, &rate, __ATOMIC_RELAXED);
        int n = snprintf(line, sizeof line, "%ld %.4f\n", __atomic_load_n(&frame_count, __ATOMIC_RELAXED), rate);
        if (n > 0 && n < (int) sizeof line) publish("progress", line, n);
    }
    return nullptr;
}

int main(int argc, char **argv) {
#ifdef __ANDROID__
    // API 24/25 ProcessBuilder cannot redirect output. Reports and markers go to files.
    int sink = open("/dev/null", O_WRONLY | O_CLOEXEC);
    if (sink < 0 || dup2(sink, STDOUT_FILENO) < 0 || dup2(sink, STDERR_FILENO) < 0) return 3;
    if (sink > STDERR_FILENO) close(sink);
    // A killed app must not leave a decoder competing with the next player session.
    if (prctl(PR_SET_PDEATHSIG, SIGKILL) || getppid() == 1) return 3;
    if ((avcodec_version() >> 16) != LIBAVCODEC_VERSION_MAJOR ||
        (avformat_version() >> 16) != LIBAVFORMAT_VERSION_MAJOR ||
        (avutil_version() >> 16) != LIBAVUTIL_VERSION_MAJOR ||
        (swscale_version() >> 16) != LIBSWSCALE_VERSION_MAJOR) return 3;
#endif
    setpriority(PRIO_PROCESS, 0, 10);
    char pid[24];
    int n = snprintf(pid, sizeof pid, "%d\n", (int) getpid());
    publish("pid", pid, n);
    pthread_t reporter;
    if (pthread_create(&reporter, nullptr, report_progress, nullptr) == 0) pthread_detach(reporter);
    return comskip_main(argc, argv);
}
