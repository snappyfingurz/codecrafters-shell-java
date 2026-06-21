import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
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
            String input = scanner.nextLine().trim();
            
            if (input.isEmpty()) {
                continue;
            }
            
            if (input.equals("exit")) {
                break;
            } else if (input.equals("jobs")) {
                displayJobsAndReap(backgroundJobs);
            } else if (input.equals("pwd")) {
                System.out.println(currentDirectory);
            } else if (input.startsWith("cd ")) {
                String directory = input.substring(3);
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
            } else if (input.startsWith("echo ")) {
                List<String> echoArguments = parseArguments(input.substring(5));
                Redirection redirection = extractRedirections(echoArguments, currentDirectory);
                String echoOutput = String.join(" ", redirection.commandArguments);

                if (redirection.standardOutputFile != null) {
                    if (redirection.appendStandardOutput) {
                        Files.writeString(redirection.standardOutputFile, echoOutput + System.lineSeparator(),
                                StandardOpenOption.CREATE, StandardOpenOption.APPEND);
                    } else {
                        Files.writeString(redirection.standardOutputFile, echoOutput + System.lineSeparator());
                    }
                } else {
                    System.out.println(echoOutput);
                }
                if (redirection.standardErrorFile != null) {
                    if (redirection.appendStandardError) {
                        Files.writeString(redirection.standardErrorFile, "", StandardOpenOption.CREATE,
                                StandardOpenOption.APPEND);
                    } else {
                        Files.writeString(redirection.standardErrorFile, "");
                    }
                }
            } else if (input.startsWith("type ")) {
                String cmd = input.substring(5);
                if (cmd.equals("cd") || cmd.equals("echo") || cmd.equals("exit") || cmd.equals("jobs")
                        || cmd.equals("pwd") || cmd.equals("type")) {
                    System.out.println(cmd + " is a shell builtin");
                } else {
                    String fullPath = findInPath(cmd);
                    if (fullPath != null) {
                        System.out.println(cmd + " is " + fullPath);
                    } else {
                        System.out.println(cmd + ": not found");
                    }
                }
            } else {
                List<String> commandArguments = parseArguments(input);
                int pipelineIndex = commandArguments.indexOf("|");
                if (pipelineIndex >= 0) {
                    List<String> firstCommand = new ArrayList<>(commandArguments.subList(0, pipelineIndex));
                    List<String> secondCommand = new ArrayList<>(commandArguments.subList(pipelineIndex + 1,
                            commandArguments.size()));
                    runPipeline(firstCommand, secondCommand, currentDirectory);
                    continue;
                }

                Redirection redirection = extractRedirections(commandArguments, currentDirectory);
                commandArguments = redirection.commandArguments;
                boolean background = commandArguments.get(commandArguments.size() - 1).equals("&");
                if (background) {
                    commandArguments.remove(commandArguments.size() - 1);
                }

                String cmd = commandArguments.get(0);
                String fullPath = findInPath(cmd);
                
                if (fullPath != null) {
                    ProcessBuilder pb = new ProcessBuilder(commandArguments);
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
                    if (background) {
                        int jobNumber = nextJobNumber(backgroundJobs);
                        backgroundJobs.add(new BackgroundJob(jobNumber, process, input));
                        System.out.println("[" + jobNumber + "] " + process.pid());
                    } else {
                        process.waitFor();
                    }
                } else {
                    System.out.println(input + ": command not found");
                }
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

    private static void runPipeline(List<String> firstCommand, List<String> secondCommand, Path currentDirectory)
            throws Exception {
        String firstCommandPath = findInPath(firstCommand.get(0));
        String secondCommandPath = findInPath(secondCommand.get(0));
        if (firstCommandPath == null || secondCommandPath == null) {
            String command = firstCommandPath == null ? firstCommand.get(0) : secondCommand.get(0);
            System.out.println(command + ": command not found");
            return;
        }

        ProcessBuilder firstBuilder = new ProcessBuilder(firstCommand);
        firstBuilder.directory(currentDirectory.toFile());
        firstBuilder.redirectInput(ProcessBuilder.Redirect.INHERIT);
        firstBuilder.redirectOutput(ProcessBuilder.Redirect.PIPE);
        firstBuilder.redirectError(ProcessBuilder.Redirect.INHERIT);

        ProcessBuilder secondBuilder = new ProcessBuilder(secondCommand);
        secondBuilder.directory(currentDirectory.toFile());
        secondBuilder.redirectInput(ProcessBuilder.Redirect.PIPE);
        secondBuilder.redirectOutput(ProcessBuilder.Redirect.INHERIT);
        secondBuilder.redirectError(ProcessBuilder.Redirect.INHERIT);

        Process firstProcess = firstBuilder.start();
        Process secondProcess = secondBuilder.start();
        Thread pipeThread = new Thread(() -> copyOutput(firstProcess, secondProcess));
        pipeThread.start();

        firstProcess.waitFor();
        pipeThread.join();
        secondProcess.waitFor();
    }

    private static void copyOutput(Process source, Process destination) {
        try (InputStream input = source.getInputStream(); OutputStream output = destination.getOutputStream()) {
            byte[] buffer = new byte[8192];
            int bytesRead;
            while ((bytesRead = input.read(buffer)) != -1) {
                output.write(buffer, 0, bytesRead);
                output.flush();
            }
        } catch (IOException ignored) {
            // The destination can close its input early (for example, head -n 5).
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
