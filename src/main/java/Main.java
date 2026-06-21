import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.io.PrintStream;
import java.io.PipedInputStream;
import java.io.PipedOutputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.nio.file.StandardOpenOption;
import java.util.ArrayList;
import java.util.List;
import java.util.Scanner;

public class Main {
    public static void main(String[] args) throws Exception {
        Scanner scanner = new Scanner(System.in);
        Path currentDirectory = Paths.get("").toAbsolutePath().normalize();
        List<BackgroundJob> backgroundJobs = new ArrayList<>();
        
        while (true) {
            reapCompletedJobs(backgroundJobs);
            System.out.print("$ ");
            if (!scanner.hasNextLine()) {
                break;
            }
            String input = scanner.nextLine().trim();
            
            if (input.isEmpty()) {
                continue;
            }
            
            List<String> commandArguments = parseArguments(input);
            if (commandArguments.isEmpty()) {
                continue;
            }

            int pipelineIndex = commandArguments.indexOf("|");
            if (pipelineIndex >= 0) {
                runPipeline(commandArguments, currentDirectory);
                continue;
            }

            boolean background = commandArguments.get(commandArguments.size() - 1).equals("&");
            if (background) {
                commandArguments.remove(commandArguments.size() - 1);
            }

            if (commandArguments.isEmpty()) {
                continue;
            }

            String cmd = commandArguments.get(0);

            if (cmd.equals("exit")) {
                break;
            }

            if (cmd.equals("jobs")) {
                displayJobsAndReap(backgroundJobs);
                continue;
            }

            if (cmd.equals("cd")) {
                String directory = "~";
                if (commandArguments.size() > 1) {
                    directory = commandArguments.get(1);
                }
                if (directory.equals("~")) {
                    directory = System.getenv("HOME");
                }
                Path targetDirectory = Paths.get(directory);

                if (!targetDirectory.isAbsolute()) {
                    targetDirectory = currentDirectory.resolve(targetDirectory);
                }

                if (Files.isDirectory(targetDirectory)) {
                    currentDirectory = targetDirectory.toRealPath();
                } else {
                    System.out.println("cd: " + directory + ": No such file or directory");
                }
                continue;
            }

            if (background) {
                Redirection redirection = extractRedirections(commandArguments, currentDirectory);
                List<String> realArgs = redirection.commandArguments;
                if (realArgs.isEmpty()) continue;
                String backgroundCmd = realArgs.get(0);
                String fullPath = findInPath(backgroundCmd);
                if (fullPath != null) {
                    ProcessBuilder pb = new ProcessBuilder(realArgs);
                    pb.directory(currentDirectory.toFile());
                    pb.redirectInput(ProcessBuilder.Redirect.INHERIT);
                    if (redirection.standardErrorFile != null) {
                        if (redirection.appendStandardError) {
                            pb.redirectError(ProcessBuilder.Redirect.appendTo(redirection.standardErrorFile.toFile()));
                        } else {
                            pb.redirectError(redirection.standardErrorFile.toFile());
                        }
                    } else {
                        pb.redirectError(ProcessBuilder.Redirect.INHERIT);
                    }
                    if (redirection.standardOutputFile != null) {
                        if (redirection.appendStandardOutput) {
                            pb.redirectOutput(ProcessBuilder.Redirect.appendTo(redirection.standardOutputFile.toFile()));
                        } else {
                            pb.redirectOutput(redirection.standardOutputFile.toFile());
                        }
                    } else {
                        pb.redirectOutput(ProcessBuilder.Redirect.INHERIT);
                    }
                    Process process = pb.start();
                    int jobNumber = nextJobNumber(backgroundJobs);
                    backgroundJobs.add(new BackgroundJob(jobNumber, process, input));
                    System.out.println("[" + jobNumber + "] " + process.pid());
                } else {
                    System.out.println(backgroundCmd + ": command not found");
                }
            } else {
                executeStage(commandArguments, System.in, System.out, currentDirectory);
            }
        }
        
        scanner.close();
    }

    private static String findInPath(String cmd) {
        String pathEnv = System.getenv("PATH");
        if (pathEnv != null) {
            String[] directories = pathEnv.split(File.pathSeparator);
            for (String dir : directories) {
                Path fullPath = Paths.get(dir, cmd);
                if (Files.isExecutable(fullPath)) {
                    return fullPath.toString();
                }
            }
        }
        return null;
    }

    private static Redirection extractRedirections(List<String> arguments, Path currentDirectory) {
        List<String> commandArguments = new ArrayList<>();
        Path standardOutputFile = null;
        Path standardErrorFile = null;
        boolean appendStandardOutput = false;
        boolean appendStandardError = false;

        for (int index = 0; index < arguments.size(); index++) {
            String argument = arguments.get(index);
            if ((argument.equals(">") || argument.equals("1>") || argument.equals(">>")
                    || argument.equals("1>>") || argument.equals("2>") || argument.equals("2>>"))
                    && index + 1 < arguments.size()) {
                Path file = resolvePath(arguments.get(++index), currentDirectory);
                if (argument.equals("2>") || argument.equals("2>>")) {
                    standardErrorFile = file;
                    appendStandardError = argument.equals("2>>");
                } else {
                    standardOutputFile = file;
                    appendStandardOutput = argument.equals(">>") || argument.equals("1>>");
                }
            } else {
                commandArguments.add(argument);
            }
        }
        return new Redirection(commandArguments, standardOutputFile, standardErrorFile, appendStandardOutput,
                appendStandardError);
    }

    private static Path resolvePath(String path, Path currentDirectory) {
        Path resolvedPath = Paths.get(path);
        return resolvedPath.isAbsolute() ? resolvedPath : currentDirectory.resolve(resolvedPath);
    }

    private static void reapCompletedJobs(List<BackgroundJob> backgroundJobs) {
        List<BackgroundJob> completedJobs = new ArrayList<>();

        for (int index = 0; index < backgroundJobs.size(); index++) {
            BackgroundJob job = backgroundJobs.get(index);
            if (!job.process.isAlive()) {
                String command = job.command.substring(0, job.command.length() - 1).trim();
                System.out.printf("[%d]%c  %-24s%s%n", job.number, markerFor(index, backgroundJobs.size()), "Done", command);
                completedJobs.add(job);
            }
        }

        backgroundJobs.removeAll(completedJobs);
    }

    private static void displayJobsAndReap(List<BackgroundJob> backgroundJobs) {
        List<BackgroundJob> completedJobs = new ArrayList<>();

        for (int index = 0; index < backgroundJobs.size(); index++) {
            BackgroundJob job = backgroundJobs.get(index);
            boolean running = job.process.isAlive();
            String command = running ? job.command : job.command.substring(0, job.command.length() - 1).trim();
            System.out.printf("[%d]%c  %-24s%s%n", job.number, markerFor(index, backgroundJobs.size()),
                    running ? "Running" : "Done", command);

            if (!running) {
                completedJobs.add(job);
            }
        }

        backgroundJobs.removeAll(completedJobs);
    }

    private static char markerFor(int index, int jobCount) {
        return index == jobCount - 1 ? '+' : index == jobCount - 2 ? '-' : ' ';
    }

    private static int nextJobNumber(List<BackgroundJob> backgroundJobs) {
        int highestJobNumber = 0;
        for (BackgroundJob job : backgroundJobs) {
            highestJobNumber = Math.max(highestJobNumber, job.number);
        }
        return highestJobNumber + 1;
    }

    private static boolean isBuiltin(String cmd) {
        return cmd.equals("cd") || cmd.equals("echo") || cmd.equals("exit") || cmd.equals("jobs")
                || cmd.equals("pwd") || cmd.equals("type");
    }

    private static void runPipeline(List<String> commandArguments, Path currentDirectory) {
        List<List<String>> stages = new ArrayList<>();
        List<String> currentStage = new ArrayList<>();
        for (String arg : commandArguments) {
            if (arg.equals("|")) {
                if (currentStage.isEmpty()) {
                    System.out.println("syntax error near unexpected token '|'");
                    return;
                }
                stages.add(currentStage);
                currentStage = new ArrayList<>();
            } else {
                currentStage.add(arg);
            }
        }
        if (!currentStage.isEmpty()) {
            stages.add(currentStage);
        } else {
            System.out.println("syntax error near unexpected token '|'");
            return;
        }

        int numStages = stages.size();
        if (numStages < 2) {
            if (numStages == 1) {
                executeStage(stages.get(0), System.in, System.out, currentDirectory);
            }
            return;
        }

        List<PipedOutputStream> posList = new ArrayList<>();
        List<PipedInputStream> pisList = new ArrayList<>();
        try {
            for (int i = 0; i < numStages - 1; i++) {
                PipedOutputStream pos = new PipedOutputStream();
                PipedInputStream pis = new PipedInputStream(pos);
                posList.add(pos);
                pisList.add(pis);
            }
        } catch (IOException e) {
            e.printStackTrace();
            return;
        }

        Thread[] threads = new Thread[numStages];

        for (int i = 0; i < numStages; i++) {
            final int index = i;
            final List<String> stageCmd = stages.get(i);
            
            InputStream stageIn = (index == 0) ? System.in : pisList.get(index - 1);
            OutputStream stageOut = (index == numStages - 1) ? System.out : posList.get(index);

            threads[i] = new Thread(() -> {
                try {
                    executeStage(stageCmd, stageIn, stageOut, currentDirectory);
                } finally {
                    if (index > 0) {
                        try {
                            pisList.get(index - 1).close();
                        } catch (IOException ignored) {}
                    }
                    if (index < numStages - 1) {
                        try {
                            posList.get(index).close();
                        } catch (IOException ignored) {}
                    }
                }
            });
            threads[i].start();
        }

        for (Thread thread : threads) {
            try {
                thread.join();
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
        }
    }

    private static void executeStage(List<String> stageCmd, InputStream in, OutputStream out, Path currentDirectory) {
        if (stageCmd.isEmpty()) return;
        String cmd = stageCmd.get(0);
        if (isBuiltin(cmd)) {
            runBuiltinStage(stageCmd, in, out, currentDirectory);
        } else {
            runExternalStage(stageCmd, in, out, currentDirectory);
        }
    }

    private static void runBuiltinStage(List<String> stageArgs, InputStream in, OutputStream out, Path currentDirectory) {
        String cmd = stageArgs.get(0);
        List<String> args = stageArgs.subList(1, stageArgs.size());
        Redirection redirection = extractRedirections(args, currentDirectory);
        
        OutputStream targetOut = out;
        if (redirection.standardOutputFile != null) {
            try {
                if (redirection.appendStandardOutput) {
                    targetOut = Files.newOutputStream(redirection.standardOutputFile,
                            StandardOpenOption.CREATE, StandardOpenOption.APPEND);
                } else {
                    targetOut = Files.newOutputStream(redirection.standardOutputFile,
                            StandardOpenOption.CREATE, StandardOpenOption.TRUNCATE_EXISTING, StandardOpenOption.WRITE);
                }
            } catch (IOException e) {
                System.err.println(e.getMessage());
                return;
            }
        }
        
        if (redirection.standardErrorFile != null) {
            try {
                if (redirection.appendStandardError) {
                    Files.writeString(redirection.standardErrorFile, "", StandardOpenOption.CREATE, StandardOpenOption.APPEND);
                } else {
                    Files.writeString(redirection.standardErrorFile, "", StandardOpenOption.CREATE, StandardOpenOption.TRUNCATE_EXISTING, StandardOpenOption.WRITE);
                }
            } catch (IOException ignored) {}
        }
        
        PrintStream writer = new PrintStream(targetOut, true);
        
        if (cmd.equals("echo")) {
            String echoOutput = String.join(" ", redirection.commandArguments);
            writer.println(echoOutput);
        } else if (cmd.equals("type")) {
            if (!redirection.commandArguments.isEmpty()) {
                String target = redirection.commandArguments.get(0);
                if (isBuiltin(target)) {
                    writer.println(target + " is a shell builtin");
                } else {
                    String fullPath = findInPath(target);
                    if (fullPath != null) {
                        writer.println(target + " is " + fullPath);
                    } else {
                        writer.println(target + ": not found");
                    }
                }
            }
        } else if (cmd.equals("pwd")) {
            writer.println(currentDirectory);
        } else if (cmd.equals("exit")) {
            System.exit(0);
        }
        
        if (redirection.standardOutputFile != null) {
            try {
                targetOut.close();
            } catch (IOException ignored) {}
        }
    }

    private static void runExternalStage(List<String> stageArgs, InputStream in, OutputStream out, Path currentDirectory) {
        Redirection redirection = extractRedirections(stageArgs, currentDirectory);
        List<String> commandArguments = redirection.commandArguments;
        if (commandArguments.isEmpty()) return;
        String cmd = commandArguments.get(0);
        String fullPath = findInPath(cmd);
        
        if (fullPath == null) {
            System.out.println(cmd + ": command not found");
            return;
        }
        
        try {
            ProcessBuilder pb = new ProcessBuilder(commandArguments);
            pb.directory(currentDirectory.toFile());
            
            if (in == System.in) {
                pb.redirectInput(ProcessBuilder.Redirect.INHERIT);
            } else {
                pb.redirectInput(ProcessBuilder.Redirect.PIPE);
            }
            
            if (redirection.standardOutputFile != null) {
                if (redirection.appendStandardOutput) {
                    pb.redirectOutput(ProcessBuilder.Redirect.appendTo(redirection.standardOutputFile.toFile()));
                } else {
                    pb.redirectOutput(redirection.standardOutputFile.toFile());
                }
            } else if (out == System.out) {
                pb.redirectOutput(ProcessBuilder.Redirect.INHERIT);
            } else {
                pb.redirectOutput(ProcessBuilder.Redirect.PIPE);
            }
            
            if (redirection.standardErrorFile != null) {
                if (redirection.appendStandardError) {
                    pb.redirectError(ProcessBuilder.Redirect.appendTo(redirection.standardErrorFile.toFile()));
                } else {
                    pb.redirectError(redirection.standardErrorFile.toFile());
                }
            } else {
                pb.redirectError(ProcessBuilder.Redirect.INHERIT);
            }
            
            Process process = pb.start();
            
            Thread inputThread = null;
            if (in != System.in) {
                inputThread = new Thread(() -> {
                    try (OutputStream procOut = process.getOutputStream()) {
                        byte[] buffer = new byte[1024];
                        int bytesRead;
                        while ((bytesRead = in.read(buffer)) != -1) {
                            procOut.write(buffer, 0, bytesRead);
                        }
                    } catch (IOException ignored) {}
                });
                inputThread.start();
            } else {
                process.getOutputStream().close();
            }
            
            if (redirection.standardOutputFile == null && out != System.out) {
                try (InputStream procIn = process.getInputStream()) {
                    byte[] buffer = new byte[1024];
                    int bytesRead;
                    while ((bytesRead = procIn.read(buffer)) != -1) {
                        out.write(buffer, 0, bytesRead);
                    }
                } catch (IOException ignored) {
                    process.destroy();
                }
            }
            
            process.waitFor();
            if (inputThread != null) {
                inputThread.join();
            }
        } catch (Exception e) {
            e.printStackTrace();
        }
    }

    private static class Redirection {
        private final List<String> commandArguments;
        private final Path standardOutputFile;
        private final Path standardErrorFile;
        private final boolean appendStandardOutput;
        private final boolean appendStandardError;

        private Redirection(List<String> commandArguments, Path standardOutputFile, Path standardErrorFile,
                boolean appendStandardOutput, boolean appendStandardError) {
            this.commandArguments = commandArguments;
            this.standardOutputFile = standardOutputFile;
            this.standardErrorFile = standardErrorFile;
            this.appendStandardOutput = appendStandardOutput;
            this.appendStandardError = appendStandardError;
        }
    }

    private static class BackgroundJob {
        private final int number;
        private final Process process;
        private final String command;

        private BackgroundJob(int number, Process process, String command) {
            this.number = number;
            this.process = process;
            this.command = command;
        }
    }

    private static List<String> parseArguments(String input) {
        List<String> arguments = new ArrayList<>();
        StringBuilder argument = new StringBuilder();
        char activeQuote = '\0';
        boolean escaped = false;
        boolean hasArgument = false;

        for (int index = 0; index < input.length(); index++) {
            char character = input.charAt(index);
            if (escaped) {
                argument.append(character);
                hasArgument = true;
                escaped = false;
            } else if (character == '\\' && activeQuote == '"'
                    && index + 1 < input.length()
                    && (input.charAt(index + 1) == '"' || input.charAt(index + 1) == '\\')) {
                argument.append(input.charAt(++index));
                hasArgument = true;
            } else if (character == '\\' && activeQuote == '\0') {
                escaped = true;
                hasArgument = true;
            } else if ((character == '\'' || character == '"') && activeQuote == '\0') {
                activeQuote = character;
                hasArgument = true;
            } else if (character == activeQuote) {
                activeQuote = '\0';
            } else if (Character.isWhitespace(character) && activeQuote == '\0') {
                if (hasArgument) {
                    arguments.add(argument.toString());
                    argument.setLength(0);
                    hasArgument = false;
                }
            } else {
                argument.append(character);
                hasArgument = true;
            }
        }

        if (hasArgument) {
            arguments.add(argument.toString());
        }

        return arguments;
    }
}
