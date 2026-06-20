import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.*;

/**
 * Mini Unix-like shell:
 * - Builtins: pwd, cd, echo, type, exit, jobs
 * - External commands via PATH
 * - Background execution with '&'
 * - Simple parsing with quotes and backslashes
 */
public class Shell {

    private static final Set<String> BUILTINS = new HashSet<>(
            Arrays.asList("pwd", "cd", "echo", "type", "exit", "jobs")
    );

    private Path currentDirectory = Paths.get(System.getProperty("user.dir"));

    private static class Job {
        final int id;
        final Process process;
        final String command;

        Job(int id, Process process, String command) {
            this.id = id;
            this.process = process;
            this.command = command;
        }
    }

    private final List<Job> jobs = new ArrayList<>();
    private int nextJobId = 1;

    public void run() throws IOException {
        BufferedReader reader = new BufferedReader(new InputStreamReader(System.in));

        while (true) {
            reapFinishedJobs();
            System.out.print("$ ");

            String line = reader.readLine();
            if (line == null) {
                // EOF
                break;
            }

            line = line.trim();
            if (line.isEmpty()) {
                continue;
            }

            List<String> args = parseCommand(line);
            if (args.isEmpty()) {
                continue;
            }

            String cmd = args.get(0);

            if (cmd.equals("exit")) {
                handleExit(args);
                break;
            } else if (cmd.equals("echo")) {
                handleEcho(args);
            } else if (cmd.equals("type")) {
                handleType(args);
            } else if (cmd.equals("cd")) {
                handleCd(args);
            } else if (cmd.equals("pwd")) {
                handlePwd();
            } else if (cmd.equals("jobs")) {
                handleJobs();
            } else {
                boolean background = false;
                if (!args.isEmpty() && args.get(args.size() - 1).equals("&")) {
                    background = true;
                    args = new ArrayList<>(args);
                    args.remove(args.size() - 1);
                }
                runExternalCommand(args, background);
            }
        }
    }

    private void handleExit(List<String> args) {
        // For CodeCrafters core tests, just exiting is enough.
        // If they pass a status like "exit 0", you can parse it here.
    }

    private void handleEcho(List<String> args) {
        if (args.size() <= 1) {
            System.out.println();
            return;
        }

        StringBuilder sb = new StringBuilder();
        for (int i = 1; i < args.size(); i++) {
            if (i > 1) sb.append(" ");
            sb.append(args.get(i));
        }
        System.out.println(sb.toString());
    }

    private void handleType(List<String> args) {
        if (args.size() < 2) {
            return;
        }

        String name = args.get(1);

        if (BUILTINS.contains(name)) {
            System.out.println(name + " is a shell builtin");
            return;
        }

        Optional<Path> executable = resolveCommand(name);

        if (executable.isPresent()) {
            System.out.println(name + " is " + executable.get().toAbsolutePath());
        } else {
            System.out.println(name + ": not found");
        }
    }

    private void handleCd(List<String> args) throws IOException {
        String target;

        if (args.size() < 2) {
            target = System.getenv("HOME");
        } else {
            target = args.get(1);
            if (target.equals("~")) {
                target = System.getenv("HOME");
            }
        }

        if (target == null || target.isEmpty()) {
            return;
        }

        Path candidate = Paths.get(target);
        Path next;

        if (candidate.isAbsolute()) {
            next = candidate.normalize();
        } else {
            next = currentDirectory.resolve(candidate).normalize();
        }

        if (!Files.exists(next) || !Files.isDirectory(next)) {
            System.out.println("cd: " + target + ": No such file or directory");
            return;
        }

        currentDirectory = next;
    }

    private void handlePwd() {
        System.out.println(currentDirectory.toAbsolutePath());
    }

    private void handleJobs() {
        for (Job job : jobs) {
            if (job.process.isAlive()) {
                System.out.println("[" + job.id + "] " + job.command);
            }
        }
    }

    private void runExternalCommand(List<String> args, boolean background) {
        if (args.isEmpty()) return;

        String cmd = args.get(0);
        Optional<Path> executableOpt = resolveCommand(cmd);

        if (!executableOpt.isPresent()) {
            System.out.println(cmd + ": not found");
            return;
        }

        Path executable = executableOpt.get();
        List<String> command = new ArrayList<>();
        command.add(executable.toString());
        if (args.size() > 1) {
            command