#define _POSIX_C_SOURCE 200809L
#include <errno.h>
#include <poll.h>
#include <signal.h>
#include <sys/prctl.h>
#include <sys/types.h>
#include <sys/wait.h>
#include <unistd.h>

static int exit_code(int status) {
    if (WIFEXITED(status)) return WEXITSTATUS(status);
    return WIFSIGNALED(status) ? 128 + WTERMSIG(status) : 125;
}

int main(int argc, char **argv) {
    if (argc < 2) return 125;
    const pid_t supervisor = getpid();
    const pid_t child = fork();
    if (child < 0) return 125;
    if (child == 0) {
        // The app owns the pipe and the supervisor owns this exact child.
        if (prctl(PR_SET_PDEATHSIG, SIGKILL, 0, 0, 0) < 0 || getppid() != supervisor)
            _exit(125);
        close(STDIN_FILENO);
        execv(argv[1], argv + 1);
        _exit(126);
    }

    int status = 0;
    struct pollfd owner = { .fd = STDIN_FILENO, .events = POLLIN };
    for (;;) {
        const pid_t stopped = waitpid(child, &status, WNOHANG);
        if (stopped == child) return exit_code(status);
        if (stopped < 0 && errno != EINTR) return 125;

        const int ready = poll(&owner, 1, 100);
        if (ready == 0 || (ready < 0 && errno == EINTR)) continue;

        // This pipe carries no input; any readable data, EOF or error ends ownership.
        // The child has not been reaped, so this PID cannot refer to another process.
        kill(child, SIGKILL);
        while (waitpid(child, &status, 0) < 0 && errno == EINTR) {}
        return ready < 0 ? 125 : 0;
    }
}
