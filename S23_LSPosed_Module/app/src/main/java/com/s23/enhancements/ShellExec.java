package com.s23.enhancements;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.TimeUnit;

/**
 * Runs a shell command with merged stdout/stderr drained on a helper thread
 * and a hard timeout, so a chatty or hanging child can neither fill its pipe
 * nor block the caller forever. Returns the exit code, or -1 on failure.
 */
public final class ShellExec {

    public static final long DEFAULT_TIMEOUT_MS = 30000;
    public static final int MAX_CAPTURE_BYTES = 4 * 1024 * 1024;

    public static final class Result {
        public final int exitCode;
        public final String output;

        Result(int exitCode, String output) {
            this.exitCode = exitCode;
            this.output = output;
        }
    }

    private ShellExec() {
    }

    /** {@code su -c <command>} with merged output drained, output discarded. */
    public static int runSu(String command) throws IOException, InterruptedException {
        return runSu(command, null, DEFAULT_TIMEOUT_MS);
    }

    public static int runSu(String command, byte[] stdin, long timeoutMs)
            throws IOException, InterruptedException {
        return run(new String[]{"su", "-c", command}, stdin, timeoutMs).exitCode;
    }

    /** {@code su -M -c <command>} (global mount namespace) with merged output drained. */
    public static int runSuM(String command, long timeoutMs)
            throws IOException, InterruptedException {
        return runSuM(command, null, timeoutMs);
    }

    /** {@code su -M -c <command>} (global mount namespace) with optional stdin bytes. */
    public static int runSuM(String command, byte[] stdin, long timeoutMs)
            throws IOException, InterruptedException {
        return run(new String[]{"su", "-M", "-c", command}, stdin, timeoutMs).exitCode;
    }

    /** Capture merged stdout/stderr from {@code su -c <command>}; empty string on failure. */
    public static String captureSu(String command) {
        try {
            Result r = runCapture(new String[]{"su", "-c", command}, null, DEFAULT_TIMEOUT_MS);
            return r.exitCode == 0 ? r.output : "";
        } catch (Throwable ignored) {
            return "";
        }
    }

    /** POSIX single-quote wrapper safe for any dynamic path/value passed to {@code sh -c}. */
    public static String quoteArg(String arg) {
        if (arg == null) return "''";
        return "'" + arg.replace("'", "'\\''") + "'";
    }

    /** True for conservative identifiers (paths, property values) with no whitespace or shell syntax. */
    public static boolean isSafeToken(String token) {
        if (token == null || token.isEmpty()) return false;
        for (int i = 0; i < token.length(); i++) {
            char c = token.charAt(i);
            boolean ok = (c >= 'a' && c <= 'z')
                    || (c >= 'A' && c <= 'Z')
                    || (c >= '0' && c <= '9')
                    || c == '.' || c == '_' || c == '-' || c == '/' || c == ':';
            if (!ok) return false;
        }
        return true;
    }

    /** Capture merged stdout/stderr as text. */
    public static Result runCapture(String[] argv, byte[] stdin, long timeoutMs)
            throws IOException, InterruptedException {
        return run(argv, stdin, timeoutMs);
    }

    private static Result run(String[] argv, byte[] stdin, long timeoutMs)
            throws IOException, InterruptedException {
        ProcessBuilder pb = new ProcessBuilder(argv);
        pb.redirectErrorStream(true);
        Process process = pb.start();
        ByteArrayOutputStream capture = new ByteArrayOutputStream();
        Thread drainer = startDrainer(process.getInputStream(), capture);
        Thread stdinThread = writeStdinAsync(process, stdin);
        Integer exit;
        try {
            exit = await(process, timeoutMs);
        } finally {
            if (process.isAlive()) {
                process.destroyForcibly();
            }
            closeQuietly(process.getOutputStream());
            joinQuietly(stdinThread);
            joinQuietly(drainer);
        }
        byte[] bytes;
        synchronized (capture) {
            bytes = capture.toByteArray();
        }
        return new Result(exit == null ? -1 : exit, decode(bytes));
    }

    /**
     * Capture raw stdout bytes (stderr drained and discarded separately so a
     * full stderr pipe cannot stall the child). Returns null on failure.
     */
    public static byte[] runCaptureBytes(String[] argv, long timeoutMs)
            throws IOException, InterruptedException {
        Process process = new ProcessBuilder(argv).start();
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        Thread drainer = startDrainer(process.getInputStream(), out);
        Thread errDrainer = startDrainer(process.getErrorStream(), null);
        Integer exit;
        try {
            exit = await(process, timeoutMs);
        } finally {
            if (process.isAlive()) {
                process.destroyForcibly();
            }
            closeQuietly(process.getOutputStream());
            joinQuietly(drainer);
            joinQuietly(errDrainer);
        }
        if (exit != null && exit == 0) {
            synchronized (out) {
                return out.toByteArray();
            }
        }
        return null;
    }

    /** Write stdin bytes on a side thread so a full pipe cannot deadlock us. */
    public static Thread writeStdinAsync(Process process, byte[] stdin) {
        if (stdin == null || stdin.length == 0) {
            return null;
        }
        Thread t = new Thread(() -> {
            try (OutputStream os = process.getOutputStream()) {
                os.write(stdin);
                os.flush();
            } catch (IOException ignored) {
            }
        }, "s23enh-stdin");
        t.setDaemon(true);
        t.start();
        return t;
    }

    private static Thread startDrainer(InputStream in, ByteArrayOutputStream capture) {
        Thread t = new Thread(() -> {
            byte[] buf = new byte[8192];
            try (InputStream stream = in) {
                int n;
                while ((n = stream.read(buf)) != -1) {
                    if (capture != null) {
                        synchronized (capture) {
                            int remaining = MAX_CAPTURE_BYTES - capture.size();
                            if (remaining > 0) {
                                capture.write(buf, 0, Math.min(n, remaining));
                            }
                        }
                    }
                }
            } catch (IOException ignored) {
            }
        }, "s23enh-drain");
        t.setDaemon(true);
        t.start();
        return t;
    }

    private static void closeQuietly(OutputStream os) {
        if (os == null) return;
        try {
            os.close();
        } catch (IOException ignored) {
        }
    }

    private static Integer await(Process process, long timeoutMs) throws InterruptedException {
        boolean finished = process.waitFor(timeoutMs, TimeUnit.MILLISECONDS);
        if (!finished) {
            process.destroy();
            if (!process.waitFor(1, TimeUnit.SECONDS)) {
                process.destroyForcibly();
                process.waitFor(1, TimeUnit.SECONDS);
            }
            return null;
        }
        return process.exitValue();
    }

    private static void joinQuietly(Thread t) {
        if (t == null) {
            return;
        }
        try {
            t.join(1000);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }

    public static String decode(byte[] data) {
        return data == null ? "" : new String(data, StandardCharsets.UTF_8);
    }
}
