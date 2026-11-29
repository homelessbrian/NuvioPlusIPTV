#include <sys/resource.h>
#ifdef __ANDROID__
#include <fcntl.h>
#include <signal.h>
#include <sys/prctl.h>
#include <unistd.h>
extern "C" {
#include <libavcodec/version.h>
#include <libavformat/avformat.h>
#include <libavcodec/avcodec.h>
#include <libswscale/swscale.h>
}
#endif

extern "C" int comskip_main(int, char **);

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
    return comskip_main(argc, argv);
}
