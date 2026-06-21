#include <stdio.h>
#include <stdlib.h>
#include <string.h>
#include <unistd.h>
#include <sys/wait.h>

int is_builtin(char *cmd) {
    if (strcmp(cmd, "echo") == 0 || strcmp(cmd, "type") == 0 || strcmp(cmd, "exit") == 0) {
        return 1;
    }
    return 0;
}

void execute_builtin(char **args) {
    if (strcmp(args[0], "echo") == 0) {
        int i = 1;
        while (args[i] != NULL) {
            printf("%s", args[i]);
            if (args[i + 1] != NULL) printf(" ");
            i++;
        }
        printf("\n");
    } else if (strcmp(args[0], "type") == 0) {
        if (args[1] == NULL) return;
        if (is_builtin(args[1])) {
            printf("%s is a shell builtin\n", args[1]);
        } else {
            printf("%s not found\n", args[1]);
        }
    } else if (strcmp(args[0], "exit") == 0) {
        exit(0);
    }
}

void execute_pipeline(char ***cmds, int num_cmds) {
    int i;
    int pipefds[2 * (num_cmds - 1)];

    for (i = 0; i < num_cmds - 1; i++) {
        if (pipe(pipefds + i * 2) < 0) {
            perror("pipe");
            return;
        }
    }

    for (i = 0; i < num_cmds; i++) {
        pid_t pid = fork();
        if (pid == 0) {
            if (i != 0) {
                if (dup2(pipefds[(i - 1) * 2], STDIN_FILENO) < 0) {
                    perror("dup2");
                    exit(1);
                }
            }
            if (i != num_cmds - 1) {
                if (dup2(pipefds[i * 2 + 1], STDOUT_FILENO) < 0) {
                    perror("dup2");
                    exit(1);
                }
            }

            int j;
            for (j = 0; j < 2 * (num_cmds - 1); j++) {
                close(pipefds[j]);
            }

            if (is_builtin(cmds[i][0])) {
                execute_builtin(cmds[i]);
                exit(0);
            } else {
                execvp(cmds[i][0], cmds[i]);
                perror("execvp");
                exit(1);
            }
        } else if (pid < 0) {
            perror("fork");
            return;
        }
    }

    for (i = 0; i < 2 * (num_cmds - 1); i++) {
        close(pipefds[i]);
    }

    for (i = 0; i < num_cmds; i++) {
        wait(NULL);
    }
}