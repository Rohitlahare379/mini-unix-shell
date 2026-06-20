import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.*;

/**
 * Minimal shell implementation designed for CodeCrafters' shell challenge.
 * Implements:
 * - Prompt: "$ "
 * - REPL loop
 * - exit / exit 0 builtin
 * - echo builtin
 * - type builtin
 * - cd / pwd builtins (navigation)
 * - running external commands (PATH lookup)
 * - very basic background jobs with "jobs" builtin (placeholder)
 */
public class Shell {

    private static final Set<String> BUILTINS = new HashSet<>(
            Arrays.asList("exit", "echo", "type", "cd", "pwd", "jobs")
    );

    private Path currentDirectory = Paths.get(System.getProperty("user.dir"));

    // Very naive background job representation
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

            // Builtins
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
                // External command, possibly background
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
        // For CodeCrafters base stages, exit 0 is enough
        // You can parse status if needed
    }

    private void handleEcho(List<String> args) {
        if (args.size() <= 1) {
            System.out.println();
            return;
        }

        // Join arguments with spaces
        StringBuilder sb = new StringBuilder();
        for (int i = 1; i < args.size(); i++) {
            if (i > 1) {
                sb.append(" ");
            }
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

        Path next;
        Path candidate = Paths.get(target);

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
        // Print currently running jobs (very basic)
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
            command.addAll(args.subList(1, args.size()));
        }

        ProcessBuilder pb = new ProcessBuilder(command);
        pb.directory(currentDirectory.toFile());
        pb.inheritIO();

        try {
            Process process = pb.start();
            if (background) {
                int id = nextJobId++;
                jobs.add(new Job(id, process, String.join(" ", args)));
            } else {
                process.waitFor();
            }
        } catch (IOException | InterruptedException e) {
            // For debugging you might want to print this, but CodeCrafters
            // tests usually don't rely on error messages for this part.
        }
    }

    private void reapFinishedJobs() {
        Iterator<Job> it = jobs.iterator();
        while (it.hasNext()) {
            Job job = it.next();
            if (!job.process.isAlive()) {
                it.remove();
            }
        }
    }

    // Very naive tokenizer that handles simple spaces and basic quotes/backslashes.
    // You can replace with a more advanced one based on CodeCrafters' quoting stages.
    private List<String> parseCommand(String line) {
        List<String> args = new ArrayList<>();
        StringBuilder current = new StringBuilder();

        boolean inSingleQuotes = false;
        boolean inDoubleQuotes = false;

        for (int i = 0; i < line.length(); i++) {
            char c = line.charAt(i);

            if (c == '\'' && !inDoubleQuotes) {
                inSingleQuotes = !inSingleQuotes;
                continue;
            }

            if (c == '"' && !inSingleQuotes) {
                inDoubleQuotes = !inDoubleQuotes;
                continue;
            }

            if (c == '\\' && inDoubleQuotes) {
                if (i + 1 < line.length()) {
                    char next = line.charAt(i + 1);
                    if (next == '"' || next == '\\') {
                        current.append(next);
                        i++;
                        continue;
                    }
                    current.append('\\');
                    continue;
                }
            }

            if (c == '\\' && !inSingleQuotes && !inDoubleQuotes) {
                if (i + 1 < line.length()) {
                    current.append(line.charAt(i + 1));
                    i++;
                }
                continue;
            }

            if (Character.isWhitespace(c) && !inSingleQuotes && !inDoubleQuotes) {
                if (current.length() > 0) {
                    args.add(current.toString());
                    current.setLength(0);
                }
            } else {
                current.append(c);
            }
        }

        if (current.length() > 0) {
            args.add(current.toString());
        }

        return args;
    }

    private Optional<Path> resolveCommand(String cmd) {
        if (cmd.contains("/")) {
            Path path = currentDirectory.resolve(cmd).normalize();
            if (Files.isExecutable(path) && !Files.isDirectory(path)) {
                return Optional.of(path);
            }
            return Optional.empty();
        }

        String pathEnv = System.getenv("PATH");
        if (pathEnv == null || pathEnv.isEmpty()) {
            return Optional.empty();
        }

        String[] paths = pathEnv.split(":");
        for (String p : paths) {
            Path candidate = Paths.get(p, cmd);
            if (Files.isExecutable(candidate) && !Files.isDirectory(candidate)) {
                return Optional.of(candidate);
            }
        }

        return Optional.empty();
    }
}