import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.*;

import org.jline.reader.LineReader;
import org.jline.reader.LineReaderBuilder;
import org.jline.reader.Widget;
import org.jline.reader.LineReader.Option;
import org.jline.terminal.Terminal;
import org.jline.terminal.TerminalBuilder;
import org.jline.reader.Reference;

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
    
    // Track the last buffer state when TAB was pressed to detect double-tab
    private String lastTabBuffer = null;

    public void run() throws IOException {
        Terminal terminal = TerminalBuilder.builder()
                .system(true)
                .build();

        LineReader reader = LineReaderBuilder.builder()
                .terminal(terminal)
                .option(Option.AUTO_MENU, false)
                .option(Option.AUTO_LIST, false)
                .option(Option.INSERT_TAB, false)
                .option(Option.DISABLE_EVENT_EXPANSION, true)
                .build();

        Widget tabWidget = new Widget() {
            @Override
            public boolean apply() {
                String line = reader.getBuffer().toString();
                
                // For CodeCrafters, we only autocomplete the command (first word)
                if (line.contains(" ")) {
                    System.out.print("\007");
                    System.out.flush();
                    return true;
                }

                String word = line;
                Set<String> allCommands = new TreeSet<>();
                allCommands.addAll(BUILTINS);

                String pathEnv = System.getenv("PATH");
                if (pathEnv != null) {
                    String[] paths = pathEnv.split(File.pathSeparator);
                    for (String dirStr : paths) {
                        File dir = new File(dirStr);
                        if (dir.exists() && dir.isDirectory()) {
                            File[] files = dir.listFiles();
                            if (files != null) {
                                for (File f : files) {
                                    if (f.isFile() && f.canExecute()) {
                                        allCommands.add(f.getName());
                                    }
                                }
                            }
                        }
                    }
                }

                List<String> matches = new ArrayList<>();
                for (String cmd : allCommands) {
                    if (cmd.startsWith(word)) {
                        matches.add(cmd);
                    }
                }
                
                Collections.sort(matches);

                if (matches.isEmpty()) {
                    System.out.print("\007");
                    System.out.flush();
                    lastTabBuffer = null;
                } else if (matches.size() == 1) {
                    String match = matches.get(0);
                    reader.getBuffer().write(match.substring(word.length()) + " ");
                    lastTabBuffer = null;
                } else {
                    // Multiple matches
                    String commonPrefix = matches.get(0);
                    for (int i = 1; i < matches.size(); i++) {
                        String m = matches.get(i);
                        int j = 0;
                        while (j < commonPrefix.length() && j < m.length() && commonPrefix.charAt(j) == m.charAt(j)) {
                            j++;
                        }
                        commonPrefix = commonPrefix.substring(0, j);
                    }

                    if (commonPrefix.length() > word.length()) {
                        // We can add some characters
                        reader.getBuffer().write(commonPrefix.substring(word.length()));
                        lastTabBuffer = null;
                    } else {
                        // Cannot add characters, so ring bell
                        if (line.equals(lastTabBuffer)) {
                            // Double tab!
                            System.out.print("\r\n");
                            for (String m : matches) {
                                System.out.print(m + "  ");
                            }
                            System.out.print("\r\n");
                            // Reprint prompt and buffer using reader methods
                            reader.callWidget(LineReader.REDRAW_LINE);
                            reader.callWidget(LineReader.REDRAW_LINE);
                        } else {
                            System.out.print("\007");
                            lastTabBuffer = line;
                        }
                        System.out.flush();
                    }
                }

                return true;
            }
        };

        reader.getWidgets().put("my-tab", tabWidget);
        reader.getKeyMaps().get(LineReader.MAIN).bind(new Reference("my-tab"), "\t");

        while (true) {
            reapFinishedJobs();
            
            String line;
            try {
                lastTabBuffer = null;
                line = reader.readLine("$ ");
            } catch (org.jline.reader.UserInterruptException | org.jline.reader.EndOfFileException e) {
                break;
            }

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
                    // Remove the '&' from arguments before executing
                    args = new ArrayList<>(args);
                    args.remove(args.size() - 1);
                }
                runExternalCommand(args, background);
            }
        }
    }

    private void handleExit(List<String> args) {
        int status = 0;
        if (args.size() > 1) {
            try {
                status = Integer.parseInt(args.get(1));
            } catch (NumberFormatException ignored) {}
        }
        System.exit(status);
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

    private void handleCd(List<String> args) {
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

    private void reapFinishedJobs() {
        Iterator<Job> it = jobs.iterator();
        while (it.hasNext()) {
            Job job = it.next();
            if (!job.process.isAlive()) {
                it.remove();
            }
        }
    }

    private void runExternalCommand(List<String> args, boolean background) {
        if (args.isEmpty()) return;

        String cmd = args.get(0);
        Optional<Path> executableOpt = resolveCommand(cmd);

        if (!executableOpt.isPresent()) {
            System.out.println(cmd + ": command not found");
            return;
        }

        Path executable = executableOpt.get();
        List<String> commandArgs = new ArrayList<>();
        commandArgs.add(executable.toString());
        for (int i = 1; i < args.size(); i++) {
            commandArgs.add(args.get(i));
        }

        try {
            ProcessBuilder pb = new ProcessBuilder(commandArgs);
            pb.directory(currentDirectory.toFile());

            StringBuilder sb = new StringBuilder();
            for (int i = 0; i < args.size(); i++) {
                if (i > 0) sb.append(" ");
                sb.append(args.get(i));
            }
            String commandStr = sb.toString();
            if (background) {
                commandStr += " &";
            }

            if (!background) {
                pb.inheritIO();
                Process p = pb.start();
                p.waitFor();
            } else {
                Process p = pb.start();
                Job job = new Job(nextJobId++, p, commandStr);
                jobs.add(job);
                System.out.println("[" + job.id + "] " + p.pid());
            }
        } catch (IOException | InterruptedException e) {
            System.err.println("Execution failed: " + e.getMessage());
        }
    }

    private List<String> parseCommand(String line) {
        List<String> tokens = new ArrayList<>();
        StringBuilder current = new StringBuilder();
        boolean inSingleQuote = false;
        boolean inDoubleQuote = false;
        boolean escapeNext = false;

        for (int i = 0; i < line.length(); i++) {
            char c = line.charAt(i);

            if (escapeNext) {
                current.append(c);
                escapeNext = false;
                continue;
            }

            if (c == '\\') {
                if (inSingleQuote) {
                    current.append(c);
                } else if (inDoubleQuote) {
                    if (i + 1 < line.length() && (line.charAt(i + 1) == '"' || line.charAt(i + 1) == '\\' || line.charAt(i + 1) == '$' || line.charAt(i + 1) == '\n')) {
                        escapeNext = true;
                    } else {
                        current.append(c);
                    }
                } else {
                    escapeNext = true;
                }
                continue;
            }

            if (c == '\'') {
                if (!inDoubleQuote) {
                    inSingleQuote = !inSingleQuote;
                    continue;
                }
            }

            if (c == '"') {
                if (!inSingleQuote) {
                    inDoubleQuote = !inDoubleQuote;
                    continue;
                }
            }

            if (Character.isWhitespace(c) && !inSingleQuote && !inDoubleQuote) {
                if (current.length() > 0) {
                    tokens.add(current.toString());
                    current.setLength(0);
                }
                continue;
            }

            current.append(c);
        }

        if (current.length() > 0) {
            tokens.add(current.toString());
        }

        return tokens;
    }

    private Optional<Path> resolveCommand(String cmd) {
        if (cmd.contains("/")) {
            Path p = Paths.get(cmd);
            if (Files.isExecutable(p) && !Files.isDirectory(p)) {
                return Optional.of(p);
            }
            return Optional.empty();
        }

        String pathEnv = System.getenv("PATH");
        if (pathEnv != null) {
            String[] paths = pathEnv.split(File.pathSeparator);
            for (String dir : paths) {
                Path p = Paths.get(dir, cmd);
                if (Files.isExecutable(p) && !Files.isDirectory(p)) {
                    return Optional.of(p);
                }
            }
        }
        return Optional.empty();
    }
}
