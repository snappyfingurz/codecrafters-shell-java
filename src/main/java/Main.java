import java.io.File;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.List;
import java.util.Scanner;

public class Main {
    public static void main(String[] args) throws Exception {
        Scanner scanner = new Scanner(System.in);
        Path currentDirectory = Paths.get("").toAbsolutePath().normalize();
        
        while (true) {
            System.out.print("$ ");
            String input = scanner.nextLine().trim();
            
            if (input.isEmpty()) {
                continue;
            }
            
            if (input.equals("exit")) {
                break;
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
                int redirectIndex = findOutputRedirect(echoArguments);

                if (redirectIndex >= 0 && redirectIndex + 1 < echoArguments.size()) {
                    Path outputFile = resolvePath(echoArguments.get(redirectIndex + 1), currentDirectory);
                    Files.writeString(outputFile,
                            String.join(" ", echoArguments.subList(0, redirectIndex)) + System.lineSeparator());
                } else {
                    System.out.println(String.join(" ", echoArguments));
                }
            } else if (input.startsWith("type ")) {
                String cmd = input.substring(5);
                if (cmd.equals("cd") || cmd.equals("echo") || cmd.equals("exit") || cmd.equals("pwd") || cmd.equals("type")) {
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
                int redirectIndex = findOutputRedirect(commandArguments);
                Path outputFile = null;

                if (redirectIndex >= 0 && redirectIndex + 1 < commandArguments.size()) {
                    outputFile = resolvePath(commandArguments.get(redirectIndex + 1), currentDirectory);
                    commandArguments = new ArrayList<>(commandArguments.subList(0, redirectIndex));
                }

                String cmd = commandArguments.get(0);
                String fullPath = findInPath(cmd);
                
                if (fullPath != null) {
                    ProcessBuilder pb = new ProcessBuilder(commandArguments);
                    pb.directory(currentDirectory.toFile());
                    pb.redirectInput(ProcessBuilder.Redirect.INHERIT);
                    pb.redirectError(ProcessBuilder.Redirect.INHERIT);
                    if (outputFile != null) {
                        pb.redirectOutput(outputFile.toFile());
                    } else {
                        pb.redirectOutput(ProcessBuilder.Redirect.INHERIT);
                    }
                    Process process = pb.start();
                    process.waitFor();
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

    private static int findOutputRedirect(List<String> arguments) {
        for (int index = 0; index < arguments.size(); index++) {
            if (arguments.get(index).equals(">") || arguments.get(index).equals("1>")) {
                return index;
            }
        }
        return -1;
    }

    private static Path resolvePath(String path, Path currentDirectory) {
        Path resolvedPath = Paths.get(path);
        return resolvedPath.isAbsolute() ? resolvedPath : currentDirectory.resolve(resolvedPath);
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
