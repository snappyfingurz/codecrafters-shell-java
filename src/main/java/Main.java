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
                            procOut.flush(); // Flush input to the external process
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
                        out.flush(); // Flush output to the next pipeline stage immediately
                    }
                }
            } else {
                try (InputStream procIn = process.getInputStream()) {
                    byte[] buffer = new byte[1024];
                    int bytesRead;
                    while ((bytesRead = procIn.read(buffer)) != -1) {
                        System.out.write(buffer, 0, bytesRead);
                        System.out.flush(); // Flush directly to terminal
                    }
                }
            }

            process.waitFor();
        } catch (Exception ignored) {}
    }