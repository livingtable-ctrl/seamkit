package seamkit.build;

import java.io.IOException;
import java.nio.file.Path;
import java.time.Duration;
import java.util.List;
import java.util.concurrent.TimeUnit;

/**
 * Runs one external Java process (a server installer or a server) for silentCheck, with a timeout. The process and
 * its descendants that are still running are killed on timeout, on an interrupt, when the JVM running the build is
 * already shutting down as the run begins, and, through a shutdown hook, when that JVM shuts down while the process
 * runs (a JVM that is killed outright runs no hook). Its own messages name the program and the run directory by file
 * name; in the system's reason for a failed start, the program, the run directory and the output file are replaced
 * by their file names, and any other path the system names is passed on as it is.
 */
public final class ServerProcess {
    private ServerProcess() {}

    /**
     * The run was stopped before the process ended, by an interrupt or because the JVM is shutting down: the process
     * tree was killed and the check is cancelled.
     */
    public static final class CancelledException extends RuntimeException {
        private static final long serialVersionUID = 1L;

        /** A cancel with its message and what caused it (the interrupt, or the refused shutdown hook). */
        public CancelledException(String message, Throwable cause) {
            super(message, cause);
        }
    }

    /**
     * Runs {@code command} in {@code dir}, its standard output and error both written to {@code output}, its input
     * closed at once. While it runs, a JVM shutdown hook kills its process tree, so a build that is stopped does not
     * leave it running; the hook is removed once it has ended. If the JVM is already shutting down, so no hook can be
     * added, the process tree is killed at once and the run is cancelled.
     *
     * @return the exit code as text, or {@code "timeout"} if it was killed after {@code timeout}
     * @throws IOException only if the process could not be started; the message names the program, the directory
     *     and the output file by file name only
     * @throws CancelledException if the wait was interrupted (the thread's interrupt flag is set again) or the JVM is
     *     already shutting down; either way the process tree has been killed
     */
    public static String run(List<String> command, Path dir, Path output, Duration timeout) throws IOException {
        ProcessBuilder builder = new ProcessBuilder(command)
                .directory(dir.toFile())
                .redirectErrorStream(true)
                .redirectOutput(output.toFile());
        String program = fileName(command.get(0));
        Process process;
        try {
            process = builder.start();
        } catch (IOException e) {
            throw new IOException("Cannot start " + program + " in " + fileName(dir.toString()) + ": "
                    + startFailureReason(e, command.get(0), dir, output), e);
        }
        Thread stopOnExit = new Thread(() -> kill(process), "silentCheck: stop " + program);
        boolean hookAdded = false;
        try {
            try {
                Runtime.getRuntime().addShutdownHook(stopOnExit);
                hookAdded = true;
            } catch (IllegalStateException e) {
                // The JVM is already shutting down: nothing would stop the process later, so stop it now.
                kill(process);
                throw new CancelledException("The build is shutting down: " + program + " was killed and the check "
                        + "was cancelled.", e);
            }
            try {
                process.getOutputStream().close();
            } catch (IOException e) {
                // The process never reads its input: an input that fails to close changes nothing.
            }
            if (process.waitFor(timeout.toMillis(), TimeUnit.MILLISECONDS)) {
                return Integer.toString(process.exitValue());
            }
            kill(process);
            return "timeout";
        } catch (InterruptedException e) {
            kill(process);
            Thread.currentThread().interrupt();
            throw new CancelledException("Interrupted while waiting for " + program + ": it was killed and the "
                    + "check was cancelled.", e);
        } finally {
            if (hookAdded) {
                try {
                    Runtime.getRuntime().removeShutdownHook(stopOnExit);
                } catch (IllegalStateException e) {
                    // The JVM is already shutting down, so the hook can no longer be removed. It runs, and killing a
                    // process that has ended does nothing.
                }
            }
        }
    }

    /** The last name of a path, or the text itself if it has no separator. */
    private static String fileName(String path) {
        int slash = Math.max(path.lastIndexOf('/'), path.lastIndexOf('\\'));
        return slash < 0 ? path : path.substring(slash + 1);
    }

    /**
     * Why the start failed, from the cause of {@link ProcessBuilder#start()}'s exception (the system's error, which
     * may name the output file when it could not be opened), with the output file, the program and the directory
     * replaced by their file names should any of them appear. The output file comes first: it may lie inside the
     * directory.
     */
    private static String startFailureReason(IOException e, String program, Path dir, Path output) {
        Throwable cause = e.getCause() != null ? e.getCause() : e;
        String reason = String.valueOf(cause.getMessage());
        for (String path : List.of(output.toString(), output.toAbsolutePath().toString(), program, dir.toString(),
                dir.toAbsolutePath().toString())) {
            reason = reason.replace(path, fileName(path)).replace(path.replace('\\', '/'), fileName(path));
        }
        return reason;
    }

    /** Kills the process's descendants (deepest first), then the process, and waits briefly for each to go. */
    private static void kill(Process process) {
        List<ProcessHandle> descendants = process.descendants().toList();
        for (int i = descendants.size() - 1; i >= 0; i--) {
            descendants.get(i).destroyForcibly();
        }
        process.destroyForcibly();
        for (ProcessHandle handle : descendants) {
            handle.onExit().completeOnTimeout(handle, 30, TimeUnit.SECONDS).join();
        }
        process.onExit().completeOnTimeout(process, 30, TimeUnit.SECONDS).join();
    }
}
