import java.io.*;
import java.util.*;

public class Main {
    private static final Set<String> BUILTINS = new HashSet<>(Arrays.asList("echo", "type", "exit"));

    public static void main(String[] args) {
        Scanner scanner = new Scanner(System.in);
        while (true) {
            System.out.print("$ ");
            if (!scanner.hasNextLine()) break;
            String input = scanner.nextLine().trim();
            if (input.isEmpty()) continue;

            if (input.contains("|")) {
                executePipeline(input);
            } else {
                executeSingleCommand(input);
            }
        }
        scanner.close();
    }

    private static void executeSingleCommand(String input) {
        String[] tokens = input.split("\\s+");
        if (BUILTINS.contains(tokens[0])) {
            runBuiltin(tokens, System.out, System.in);
        } else {
            runExternal(tokens, System.out, System.in);
        }
    }

    private static void executePipeline(String input) {
        String[] stages = input.split("\\s*\\|\\s*");
        int numStages = stages.length;
        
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
            return;
        }

        Thread[] threads = new Thread[numStages];

        for (int i = 0; i < numStages; i++) {
            final int index = i;
            final String stageCmd = stages[i];
            
            InputStream stageIn = (index == 0) ? System.in : pisList.get(index - 1);
            OutputStream stageOut = (index == numStages - 1) ? System.out : posList.get(index);

            threads[i] = new Thread(() -> {
                String[] tokens = stageCmd.split("\\s+");
                if (BUILTINS.contains(tokens[0])) {
                    runBuiltin(tokens, stageOut, stageIn);
                } else {
                    runExternal(tokens, stageOut, stageIn);
                }
                
                if (index < numStages - 1) {
                    try { posList.get(index).close(); } catch (IOException ignored) {}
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

    private static void runBuiltin(String[] tokens, OutputStream out, InputStream in) {
        PrintStream writer = new PrintStream(out, true);
        if (tokens[0].equals("echo")) {
            StringBuilder sb = new StringBuilder();
            for (int i = 1; i < tokens.length; i++) {
                sb.append(tokens[i]);
                if (i < tokens.length - 1) sb.append(" ");
            }
            writer.println(sb.toString());
        } else if (tokens[0].equals("type")) {
            if (tokens.length > 1) {
                String target = tokens[1];
                if (BUILTINS.contains(target)) {
                    writer.println(target + " is a shell builtin");
                } else {
                    writer.println(target + " not found");
                }
            }
        } else if (tokens[0].equals("exit")) {
            System.exit(0);
        }
    }

    private static void runExternal(String[] tokens, OutputStream out, InputStream in) {
        try {
            ProcessBuilder pb = new ProcessBuilder(tokens);
            Process process = pb.start();

            if (in != System.in) {
                Thread inputThread = new Thread(() -> {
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

            if (out != System.out) {
                try (InputStream procIn = process.getInputStream()) {
                    byte[] buffer = new byte[1024];
                    int bytesRead;
                    while ((bytesRead = procIn.read(buffer)) != -1) {
                        out.write(buffer, 0, bytesRead);
                    }
                }
            } else {
                try (InputStream procIn = process.getInputStream()) {
                    byte[] buffer = new byte[1024];
                    int bytesRead;
                    while ((bytesRead = procIn.read(buffer)) != -1) {
                        System.out.write(buffer, 0, bytesRead);
                    }
                }
            }

            process.waitFor();
        } catch (Exception ignored) {}
    }
}