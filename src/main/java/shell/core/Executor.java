package shell.core;

import shell.builtins.BuiltinCommand;
import shell.builtins.BuiltinRegistry;
import shell.models.Pipeline;
import shell.models.Redirection;
import shell.models.SimpleCommand;

import java.io.*;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

public class Executor {
    private final BuiltinRegistry builtinRegistry;
    private final PathResolver pathResolver;
    private final Environment environment;
    private final JobManager jobManager;

    public Executor(BuiltinRegistry builtinRegistry, PathResolver pathResolver, Environment environment, JobManager jobManager) {
        this.builtinRegistry = builtinRegistry;
        this.pathResolver = pathResolver;
        this.environment = environment;
        this.jobManager = jobManager;
    }

    public int execute(Pipeline pipeline) throws Exception {
        List<SimpleCommand> commands = pipeline.getCommands();
        if (commands.isEmpty()) {
            return 0;
        }

        InputStream currentIn = System.in;
        List<Process> externalProcesses = new ArrayList<>();
        List<Thread> builtinThreads = new ArrayList<>();
        List<Thread> copiers = new ArrayList<>();

        for (int i = 0; i < commands.size(); i++) {
            SimpleCommand cmd = commands.get(i);
            boolean isLast = (i == commands.size() - 1);

            // Determine stdout for this command
            OutputStream currentOut = System.out;
            PipedInputStream nextIn = null;
            if (!isLast) {
                nextIn = new PipedInputStream();
                currentOut = new PipedOutputStream(nextIn);
            }

            // Apply redirections (override pipe if redirection is present)
            InputStream finalIn = currentIn;
            OutputStream finalOut = currentOut;
            OutputStream finalErr = System.err;
            
            File redirectOutFile = null;
            File redirectErrFile = null;

            for (Redirection red : cmd.getRedirections()) {
                File target = environment.getCwd().resolve(red.getTarget()).toFile();
                
                if (red.getType() == Redirection.Type.STDOUT || red.getType() == Redirection.Type.STDOUT_APPEND) {
                    if (finalOut != currentOut && finalOut instanceof FileOutputStream) ((FileOutputStream) finalOut).close();
                    boolean append = (red.getType() == Redirection.Type.STDOUT_APPEND);
                    FileOutputStream fos = new FileOutputStream(target, append);
                    if (builtinRegistry.isBuiltin(cmd.getCommandName())) {
                        finalOut = fos;
                    } else {
                        fos.close();
                        redirectOutFile = target;
                    }
                } else if (red.getType() == Redirection.Type.STDERR || red.getType() == Redirection.Type.STDERR_APPEND) {
                    if (finalErr != System.err && finalErr instanceof FileOutputStream) ((FileOutputStream) finalErr).close();
                    boolean append = (red.getType() == Redirection.Type.STDERR_APPEND);
                    FileOutputStream fos = new FileOutputStream(target, append);
                    if (builtinRegistry.isBuiltin(cmd.getCommandName())) {
                        finalErr = fos;
                    } else {
                        fos.close();
                        redirectErrFile = target;
                    }
                }
            }

            if (cmd.getCommandName() == null || cmd.getCommandName().isEmpty()) {
                if (finalOut != currentOut && finalOut instanceof FileOutputStream) ((FileOutputStream) finalOut).close();
                if (finalErr != System.err && finalErr instanceof FileOutputStream) ((FileOutputStream) finalErr).close();
                continue;
            }

            if (builtinRegistry.isBuiltin(cmd.getCommandName())) {
                BuiltinCommand builtin = builtinRegistry.get(cmd.getCommandName());
                InputStream finalInThread = finalIn;
                OutputStream finalOutThread = finalOut;
                OutputStream finalErrThread = finalErr;
                
                // If it's a single command, run it synchronously to mutate environment directly
                if (commands.size() == 1 && !pipeline.isRunInBackground()) {
                    int exitCode = builtin.execute(cmd.getArguments(), finalInThread, finalOutThread, finalErrThread, environment);
                    if (finalOutThread != System.out && finalOutThread instanceof FileOutputStream) finalOutThread.close();
                    if (finalErrThread != System.err && finalErrThread instanceof FileOutputStream) finalErrThread.close();
                    return exitCode;
                }

                // If in pipeline/bg, clone environment so CD doesn't mutate parent shell
                Environment envClone = environment.clone();

                Thread t = new Thread(() -> {
                    try {
                        builtin.execute(cmd.getArguments(), finalInThread, finalOutThread, finalErrThread, envClone);
                    } catch (ExitException e) {
                        // Let the thread die quietly if exit called in pipeline
                    } catch (IOException e) {
                        if (!e.getMessage().contains("Pipe broken") && !e.getMessage().contains("Broken pipe")) {
                            System.err.println("Builtin error: " + e.getMessage());
                        }
                    } catch (Exception e) {
                        System.err.println("Builtin error: " + e.getMessage());
                    } finally {
                        try {
                            if (finalOutThread != System.out) finalOutThread.close();
                            if (finalErrThread != System.err) finalErrThread.close();
                            if (finalInThread != System.in) finalInThread.close();
                        } catch (IOException ignored) {}
                    }
                });
                builtinThreads.add(t);
                t.start();
            } else {
                Path exePath = pathResolver.resolve(cmd.getCommandName());
                if (exePath == null) {
                    System.err.println(cmd.getCommandName() + ": command not found");
                    return 127;
                }

                List<String> processArgs = new ArrayList<>();
                processArgs.add(exePath.toString());
                processArgs.addAll(cmd.getArguments());

                ProcessBuilder pb = new ProcessBuilder(processArgs);
                pb.directory(environment.getCwd().toFile());

                if (finalIn == System.in) pb.redirectInput(ProcessBuilder.Redirect.INHERIT);

                if (redirectOutFile != null) {
                    pb.redirectOutput(redirectOutFile);
                } else if (finalOut == System.out) {
                    pb.redirectOutput(ProcessBuilder.Redirect.INHERIT);
                }

                if (redirectErrFile != null) {
                    pb.redirectError(redirectErrFile);
                } else if (finalErr == System.err) {
                    pb.redirectError(ProcessBuilder.Redirect.INHERIT);
                }

                Process p = pb.start();
                externalProcesses.add(p);

                if (finalIn != System.in) {
                    Thread copier = startCopier(finalIn, p.getOutputStream());
                    copiers.add(copier);
                }
                
                if (redirectOutFile == null && finalOut != System.out) {
                    Thread copier = startCopier(p.getInputStream(), finalOut);
                    copiers.add(copier);
                }
            }

            currentIn = nextIn; // Next command reads from this pipe
        }

        if (pipeline.isRunInBackground()) {
            if (!externalProcesses.isEmpty()) {
                Process lastProc = externalProcesses.get(externalProcesses.size() - 1);
                Job job = jobManager.createJob(lastProc, getPipelineString(pipeline));
                System.out.println("[" + job.getId() + "] " + lastProc.pid());
            } else {
                System.out.println("[1] Background builtin job started");
            }
            return 0; // Don't wait
        }

        // Wait for all processes/threads
        int exitCode = 0;
        for (Thread t : copiers) { t.join(); }
        for (Thread t : builtinThreads) { t.join(); }
        for (Process p : externalProcesses) { exitCode = p.waitFor(); }
        return exitCode;
    }

    private Thread startCopier(InputStream in, OutputStream out) {
        Thread t = new Thread(() -> {
            try {
                byte[] buffer = new byte[8192];
                int n;
                while ((n = in.read(buffer)) != -1) {
                    out.write(buffer, 0, n);
                    out.flush();
                }
            } catch (IOException ignored) {
            } finally {
                try {
                    out.close();
                    in.close();
                } catch (IOException ignored) {}
            }
        });
        t.setDaemon(true);
        t.start();
        return t;
    }

    private String getPipelineString(Pipeline pipeline) {
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < pipeline.getCommands().size(); i++) {
            SimpleCommand cmd = pipeline.getCommands().get(i);
            sb.append(cmd.getCommandName());
            for (String arg : cmd.getArguments()) {
                sb.append(" ").append(arg);
            }
            if (i < pipeline.getCommands().size() - 1) {
                sb.append(" | ");
            }
        }
        if (pipeline.isRunInBackground()) {
            sb.append(" &");
        }
        return sb.toString();
    }
}
