// Start Android PRoot in a separate process group. No shell or privilege changes.
#include <unistd.h>
#include <sys/prctl.h>
#include <signal.h>
#include <stdio.h>
int main(int argc, char **argv) {
    pid_t parent = getppid();
    if (argc < 2 || setsid() < 0 || prctl(PR_SET_PDEATHSIG, SIGTERM) < 0 || parent != getppid()) return 125;
    printf("LITEBOX_GROUP=%d\n", (int)getpid());
    fflush(stdout);
    execv(argv[1], argv + 1);
    perror("execv");
    return 126;
}
