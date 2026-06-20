import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.nio.file.DirectoryStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.nio.file.StandardOpenOption;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

public class Main {

    private static final String PROMPT = "$ ";
    private static final List<String> BUILTINS = Arrays.asList(
            "echo", "exit", "type", "pwd", "cd", "complete", "jobs", "history", "declare");

    private static final Map<String, CompletionSpec> PROGRAMMABLE_COMPLETIONS =
            new HashMap<>();
    private static final List<Job> JOBS = new ArrayList<>();
    private static final List<String> HISTORY = new ArrayList<>();
    private static int lastAppendedHistoryIndex = 0;
    private static final Map<String, String> VARIABLES = new HashMap<>();

    private static Path currentDirectory = Paths.get(System.getProperty("user.dir"))
            .toAbsolutePath()
            .normalize();

    private static boolean rawModeEnabled = false;
    private static boolean lastTabCompletedNothing = false;
    private static int nextJobId = 1;

    private static class Redirection {
        String outputFile;
        String errorFile;
        boolean outputAppend;
        boolean errorAppend;
    }

    private static class CompletionResult {
        String replacement;
        List<String> matches;
        boolean addSpace;

        CompletionResult(String replacement, List<String> matches, boolean addSpace) {
            this.replacement = replacement;
            this.matches = matches;
            this.addSpace = addSpace;
        }
    }

    private static class CompletionSpec {
        String option;
        String wordsText;
        List<String> words;
        String completerCommand;

        CompletionSpec(String option, String wordsText, List<String> words) {
            this.option = option;
            this.wordsText = wordsText;
            this.words = words;
        }

        CompletionSpec(String option, String completerCommand) {
            this.option = option;
            this.completerCommand = completerCommand;
            this.words = new ArrayList<>();
        }
    }

    private static class Job {
        int id;
        Process process;
        String command;
        boolean done = false;

        Job(int id, Process process, String command) {
            this.id = id;
            this.process = process;
            this.command = command;
        }
    }

    private static Path findExecutable(String command) {
        String pathEnv = System.getenv("PATH");

        if (pathEnv == null) {
            return null;
        }

        String[] dirs = pathEnv.split(
                java.util.regex.Pattern.quote(File.pathSeparator));

        for (String dir : dirs) {
            Path executable = Paths.get(dir, command);

            if (Files.exists(executable)
                    && Files.isExecutable(executable)
                    && !Files.isDirectory(executable)) {
                return executable;
            }
        }

        return null;
    }

    private static List<String> findExecutableNames(String prefix) {
        Set<String> names = new LinkedHashSet<>();
        String pathEnv = System.getenv("PATH");

        if (pathEnv == null) {
            return new ArrayList<>();
        }

        String[] dirs = pathEnv.split(
                java.util.regex.Pattern.quote(File.pathSeparator));

        for (String dir : dirs) {
            Path path = Paths.get(dir);

            if (!Files.isDirectory(path)) {
                continue;
            }

            try (DirectoryStream<Path> stream = Files.newDirectoryStream(path)) {
                for (Path entry : stream) {
                    String name = entry.getFileName().toString();

                    if (name.startsWith(prefix)
                            && Files.isExecutable(entry)
                            && !Files.isDirectory(entry)) {
                        names.add(name);
                    }
                }
            } catch (IOException ignored) {
            }
        }

        List<String> result = new ArrayList<>(names);
        Collections.sort(result);
        return result;
    }

    private static void writeToFile(
            String fileName,
            String content,
            boolean append) throws Exception {

        Path file = currentDirectory.resolve(fileName);

        if (append) {
            Files.writeString(
                    file,
                    content,
                    StandardOpenOption.CREATE,
                    StandardOpenOption.WRITE,
                    StandardOpenOption.APPEND);
        } else {
            Files.writeString(
                    file,
                    content,
                    StandardOpenOption.CREATE,
                    StandardOpenOption.WRITE,
                    StandardOpenOption.TRUNCATE_EXISTING);
        }
    }

    private static void writeStdout(
            String outputFile,
            boolean outputAppend,
            String content) throws Exception {

        if (outputFile != null) {
            writeToFile(outputFile, content, outputAppend);
        } else {
            System.out.print(content);
        }
    }

    private static void writeStderr(
            String errorFile,
            boolean errorAppend,
            String content) throws Exception {

        if (errorFile != null) {
            writeToFile(errorFile, content, errorAppend);
        } else {
            System.err.print(content);
        }
    }

    private static List<String> parseCommand(String input) {
        List<String> tokens = new ArrayList<>();
        StringBuilder current = new StringBuilder();

        boolean inSingleQuotes = false;
        boolean inDoubleQuotes = false;

        for (int i = 0; i < input.length(); i++) {
            char c = input.charAt(i);

            if (c == '\\' && !inSingleQuotes && !inDoubleQuotes) {
                if (i + 1 < input.length()) {
                    current.append(input.charAt(i + 1));
                    i++;
                }
                continue;
            }

            if (c == '\\' && inDoubleQuotes) {
                if (i + 1 < input.length()) {
                    char next = input.charAt(i + 1);

                    if (next == '"' || next == '\\' || next == '$') {
                        current.append(next);
                    } else {
                        current.append('\\');
                        current.append(next);
                    }
                    i++;
                } else {
                    current.append('\\');
                }
                continue;
            }

            if (c == '\'' && !inDoubleQuotes) {
                inSingleQuotes = !inSingleQuotes;
                continue;
            }

            if (c == '"' && !inSingleQuotes) {
                inDoubleQuotes = !inDoubleQuotes;
                continue;
            }

            if (c == '$' && !inSingleQuotes) {
                if (i + 1 < input.length() && input.charAt(i + 1) == '{') {
                    int closeBrace = input.indexOf('}', i + 2);
                    if (closeBrace != -1) {
                        String varName = input.substring(i + 2, closeBrace);
                        String val = VARIABLES.get(varName);
                        if (val != null) {
                            current.append(val);
                        }
                        i = closeBrace;
                        continue;
                    }
                } else {
                    int j = i + 1;
                    while (j < input.length()) {
                        char n = input.charAt(j);
                        if (Character.isLetterOrDigit(n) || n == '_') {
                            j++;
                        } else {
                            break;
                        }
                    }
                    if (j > i + 1) {
                        String varName = input.substring(i + 1, j);
                        String val = VARIABLES.get(varName);
                        if (val != null) {
                            current.append(val);
                        }
                        i = j - 1;
                        continue;
                    }
                }
            }

            if ((c == '1' || c == '2')
                    && i + 1 < input.length()
                    && input.charAt(i + 1) == '>'
                    && !inSingleQuotes
                    && !inDoubleQuotes) {

                addCurrentToken(tokens, current);

                if (i + 2 < input.length()
                        && input.charAt(i + 2) == '>') {
                    tokens.add(c + ">>");
                    i += 2;
                } else {
                    tokens.add(c + ">");
                    i++;
                }
                continue;
            }

            if ((c == '>' || c == '&')
                    && !inSingleQuotes
                    && !inDoubleQuotes) {

                addCurrentToken(tokens, current);

                if (c == '>'
                        && i + 1 < input.length()
                        && input.charAt(i + 1) == '>') {
                    tokens.add(">>");
                    i++;
                } else {
                    tokens.add(String.valueOf(c));
                }
                continue;
            }

            if (c == '|'
                    && !inSingleQuotes
                    && !inDoubleQuotes) {
                addCurrentToken(tokens, current);
                tokens.add("|");
                continue;
            }

            if (Character.isWhitespace(c)
                    && !inSingleQuotes
                    && !inDoubleQuotes) {
                addCurrentToken(tokens, current);
            } else {
                current.append(c);
            }
        }

        addCurrentToken(tokens, current);
        return tokens;
    }

    private static void addCurrentToken(
            List<String> tokens,
            StringBuilder current) {

        if (current.length() > 0) {
            tokens.add(current.toString());
            current.setLength(0);
        }
    }

    private static Redirection extractRedirection(List<String> parts) {
        Redirection redirection = new Redirection();

        for (int i = 0; i < parts.size(); i++) {
            String token = parts.get(i);

            if (token.equals(">") ||
                    token.equals("1>") ||
                    token.equals("2>") ||
                    token.equals(">>") ||
                    token.equals("1>>") ||
                    token.equals("2>>")) {

                if (i + 1 < parts.size()) {
                    if (token.equals("2>") || token.equals("2>>")) {
                        redirection.errorFile = parts.get(i + 1);
                        redirection.errorAppend = token.equals("2>>");
                    } else {
                        redirection.outputFile = parts.get(i + 1);
                        redirection.outputAppend = token.equals(">>")
                                || token.equals("1>>");
                    }

                    parts.remove(i + 1);
                    parts.remove(i);
                    i--;
                }
            }
        }

        return redirection;
    }

    private static boolean isBackgroundJob(List<String> parts) {
        if (!parts.isEmpty()
                && parts.get(parts.size() - 1).equals("&")) {
            parts.remove(parts.size() - 1);
            return true;
        }

        return false;
    }

    private static void executeCommand(String input) throws Exception {
        List<String> parts = parseCommand(input);

        if (parts.isEmpty()) {
            return;
        }

        Redirection redirection = extractRedirection(parts);
        boolean background = isBackgroundJob(parts);

        if (parts.isEmpty()) {
            return;
        }

        if (parts.contains("|")) {
            runPipeline(parts, redirection, background, input);
            return;
        }

        String command = parts.get(0);

        if (redirection.errorFile != null) {
            writeToFile(redirection.errorFile, "", redirection.errorAppend);
        }

        if (command.equals("exit")) {
            saveHistoryToFile();
            restoreTerminal();
            System.exit(0);
        }

        if (command.equals("pwd")) {
            writeStdout(
                    redirection.outputFile,
                    redirection.outputAppend,
                    currentDirectory + System.lineSeparator());
            return;
        }

        if (command.equals("echo")) {
            writeStdout(
                    redirection.outputFile,
                    redirection.outputAppend,
                    String.join(" ", parts.subList(1, parts.size()))
                            + System.lineSeparator());
            return;
        }

        if (command.equals("cd")) {
            changeDirectory(parts, redirection);
            return;
        }

        if (command.equals("type")) {
            runType(parts, redirection);
            return;
        }

        if (command.equals("complete")) {
            runComplete(parts, redirection);
            return;
        }

        if (command.equals("jobs")) {
            runJobs(redirection);
            return;
        }

        if (command.equals("history")) {
            runHistory(parts, redirection);
            return;
        }

        if (command.equals("declare")) {
            if (parts.size() >= 3 && parts.get(1).equals("-p")) {
                for (int i = 2; i < parts.size(); i++) {
                    String varName = parts.get(i);
                    try {
                        if (VARIABLES.containsKey(varName)) {
                            writeStdout(redirection.outputFile, redirection.outputAppend,
                                    "declare -- " + varName + "=\"" + VARIABLES.get(varName) + "\"" + System.lineSeparator());
                        } else {
                            writeStdout(redirection.outputFile, redirection.outputAppend,
                                    "declare: " + varName + ": not found" + System.lineSeparator());
                        }
                    } catch (Exception e) {
                        // ignore
                    }
                }
            } else {
                for (int i = 1; i < parts.size(); i++) {
                    String arg = parts.get(i);
                    int eqIndex = arg.indexOf('=');
                    if (eqIndex != -1) {
                        String varName = arg.substring(0, eqIndex);
                        if (isValidIdentifier(varName)) {
                            String value = arg.substring(eqIndex + 1);
                            VARIABLES.put(varName, value);
                        } else {
                            try {
                                writeStdout(redirection.outputFile, redirection.outputAppend,
                                        "declare: `" + arg + "': not a valid identifier" + System.lineSeparator());
                            } catch (Exception e) {}
                        }
                    } else {
                        if (!isValidIdentifier(arg)) {
                            try {
                                writeStdout(redirection.outputFile, redirection.outputAppend,
                                        "declare: `" + arg + "': not a valid identifier" + System.lineSeparator());
                            } catch (Exception e) {}
                        }
                    }
                }
            }
            return;
        }

        runExternal(parts, redirection, background, input);
    }

    private static void runHistory(List<String> parts, Redirection redirection) throws Exception {
        if (parts.size() >= 3 && parts.get(1).equals("-r")) {
            String filePath = parts.get(2);
            Path path = currentDirectory.resolve(filePath);
            if (Files.exists(path)) {
                List<String> lines = Files.readAllLines(path);
                for (String line : lines) {
                    if (!line.trim().isEmpty()) {
                        HISTORY.add(line);
                    }
                }
            }
            return;
        }

        if (parts.size() >= 3 && parts.get(1).equals("-w")) {
            String filePath = parts.get(2);
            Path path = currentDirectory.resolve(filePath);
            Files.write(path, HISTORY, StandardOpenOption.CREATE, StandardOpenOption.TRUNCATE_EXISTING);
            lastAppendedHistoryIndex = HISTORY.size();
            return;
        }

        if (parts.size() >= 3 && parts.get(1).equals("-a")) {
            String filePath = parts.get(2);
            Path path = currentDirectory.resolve(filePath);
            List<String> newHistory = HISTORY.subList(lastAppendedHistoryIndex, HISTORY.size());
            Files.write(path, newHistory, StandardOpenOption.CREATE, StandardOpenOption.APPEND);
            lastAppendedHistoryIndex = HISTORY.size();
            return;
        }

        int limit = HISTORY.size();
        if (parts.size() > 1) {
            try {
                limit = Integer.parseInt(parts.get(1));
            } catch (NumberFormatException e) {
                // ignore
            }
        }
        int start = Math.max(0, HISTORY.size() - limit);
        StringBuilder sb = new StringBuilder();
        for (int i = start; i < HISTORY.size(); i++) {
            sb.append(String.format("%5d  %s%n", i + 1, HISTORY.get(i)));
        }
        writeStdout(redirection.outputFile, redirection.outputAppend, sb.toString());
    }

    private static void changeDirectory(
            List<String> parts,
            Redirection redirection) throws Exception {

        if (parts.size() < 2) {
            return;
        }

        String target = parts.get(1);
        Path newPath;

        if (target.equals("~")) {
            String home = System.getenv("HOME");
            newPath = Paths.get(home);
        } else if (Paths.get(target).isAbsolute()) {
            newPath = Paths.get(target);
        } else {
            newPath = currentDirectory.resolve(target);
        }

        newPath = newPath.normalize();

        if (Files.exists(newPath) && Files.isDirectory(newPath)) {
            currentDirectory = newPath;
        } else {
            writeStderr(
                    redirection.errorFile,
                    redirection.errorAppend,
                    "cd: " + target + ": No such file or directory"
                            + System.lineSeparator());
        }
    }

    private static void runType(
            List<String> parts,
            Redirection redirection) throws Exception {

        if (parts.size() < 2) {
            return;
        }

        String target = parts.get(1);

        if (BUILTINS.contains(target)) {
            writeStdout(
                    redirection.outputFile,
                    redirection.outputAppend,
                    target + " is a shell builtin"
                            + System.lineSeparator());
            return;
        }

        Path executable = findExecutable(target);

        if (executable != null) {
            writeStdout(
                    redirection.outputFile,
                    redirection.outputAppend,
                    target + " is "
                            + executable.toAbsolutePath()
                            + System.lineSeparator());
        } else {
            writeStdout(
                    redirection.outputFile,
                    redirection.outputAppend,
                    target + ": not found"
                            + System.lineSeparator());
        }
    }

    private static void runComplete(
            List<String> parts,
            Redirection redirection) throws Exception {

        if (parts.size() >= 2 && parts.get(1).equals("-p")) {
            printCompletionSpecs(parts, redirection);
            return;
        }

        if (parts.size() >= 2 && parts.get(1).equals("-r")) {
            unregisterCompletionSpecs(parts);
            return;
        }

        if (parts.size() >= 4 && parts.get(1).equals("-C")) {
            String completer = parts.get(2);
            String command = parts.get(parts.size() - 1);
            PROGRAMMABLE_COMPLETIONS.put(
                    command,
                    new CompletionSpec("-C", completer));
            return;
        }

        if (parts.size() < 4 || !parts.get(1).equals("-W")) {
            return;
        }

        String command = parts.get(parts.size() - 1);
        List<String> words = new ArrayList<>();
        List<String> rawWords = new ArrayList<>();

        for (int i = 2; i < parts.size() - 1; i++) {
            rawWords.add(parts.get(i));

            String[] candidates = parts.get(i).split("\\s+");

            for (String candidate : candidates) {
                if (!candidate.isEmpty()) {
                    words.add(candidate);
                }
            }
        }

        PROGRAMMABLE_COMPLETIONS.put(
                command,
                new CompletionSpec("-W", String.join(" ", rawWords), words));
    }

    private static void unregisterCompletionSpecs(List<String> parts) {
        if (parts.size() == 2) {
            PROGRAMMABLE_COMPLETIONS.clear();
            return;
        }

        for (int i = 2; i < parts.size(); i++) {
            PROGRAMMABLE_COMPLETIONS.remove(parts.get(i));
        }
    }

    private static void printCompletionSpecs(
            List<String> parts,
            Redirection redirection) throws Exception {

        if (parts.size() == 2) {
            List<String> commands = new ArrayList<>(
                    PROGRAMMABLE_COMPLETIONS.keySet());
            Collections.sort(commands);

            for (String command : commands) {
                printCompletionSpec(command, redirection);
            }

            return;
        }

        for (int i = 2; i < parts.size(); i++) {
            String command = parts.get(i);

            if (PROGRAMMABLE_COMPLETIONS.containsKey(command)) {
                printCompletionSpec(command, redirection);
            } else {
                writeStderr(
                        redirection.errorFile,
                        redirection.errorAppend,
                        "complete: " + command
                                + ": no completion specification"
                                + System.lineSeparator());
            }
        }
    }

    private static void printCompletionSpec(
            String command,
            Redirection redirection) throws Exception {

        CompletionSpec spec = PROGRAMMABLE_COMPLETIONS.get(command);

        writeStdout(
                redirection.outputFile,
                redirection.outputAppend,
                "complete " + spec.option + " '"
                        + (spec.option.equals("-W")
                        ? spec.wordsText
                        : spec.completerCommand)
                        + "' "
                        + command + System.lineSeparator());
    }

    private static void runExternal(
            List<String> parts,
            Redirection redirection,
            boolean background,
            String originalCommand) throws Exception {

        try {
            ProcessBuilder pb = new ProcessBuilder(parts);
            pb.directory(currentDirectory.toFile());
            pb.redirectInput(ProcessBuilder.Redirect.INHERIT);

            if (redirection.errorFile != null) {
                File err = currentDirectory
                        .resolve(redirection.errorFile)
                        .toFile();

                if (redirection.errorAppend) {
                    pb.redirectError(ProcessBuilder.Redirect.appendTo(err));
                } else {
                    pb.redirectError(err);
                }
            } else {
                pb.redirectError(ProcessBuilder.Redirect.INHERIT);
            }

            if (redirection.outputFile != null) {
                File out = currentDirectory
                        .resolve(redirection.outputFile)
                        .toFile();

                if (redirection.outputAppend) {
                    pb.redirectOutput(ProcessBuilder.Redirect.appendTo(out));
                } else {
                    pb.redirectOutput(out);
                }
            } else {
                pb.redirectOutput(ProcessBuilder.Redirect.INHERIT);
            }

            Process process = pb.start();

            if (!background) {
                process.waitFor();
            } else {
                addJob(process, originalCommand);
            }
        } catch (IOException e) {
            writeStderr(
                    redirection.errorFile,
                    redirection.errorAppend,
                    parts.get(0) + ": command not found"
                            + System.lineSeparator());
        }
    }

    private static void reapFinishedJobs() {
        for (Job job : JOBS) {
            if (!job.done && !job.process.isAlive()) {
                job.done = true;
            }
        }
    }

    private static void checkAndPrintFinishedJobs() {
        boolean removedAny = false;
        int n = JOBS.size();
        for (int i = 0; i < n; i++) {
            Job job = JOBS.get(i);
            if (!job.done && !job.process.isAlive()) {
                job.done = true;
                String marker = " ";
                if (i == n - 1) {
                    marker = "+";
                } else if (i == n - 2) {
                    marker = "-";
                }
                String msg = String.format("[%d]%s  %-24s%s", job.id, marker, "Done", job.command);
                System.out.print(msg + terminalLineSeparator());
                removedAny = true;
            }
        }
        if (removedAny) {
            JOBS.removeIf(job -> job.done);
        }
    }

    private static void addJob(Process process, String command) {

        // Trim first so trailing whitespace after '&' doesn't hide it,
        // then strip the trailing '&' (and any space before it) so the
        // stored command never accidentally keeps/loses the marker.
        command = command.trim();

        if (command.endsWith("&")) {
            command = command.substring(0, command.length() - 1).trim();
        }

        int jobId = 1;
        while (true) {
            boolean found = false;
            for (Job job : JOBS) {
                if (job.id == jobId) {
                    found = true;
                    break;
                }
            }
            if (!found) {
                break;
            }
            jobId++;
        }

        JOBS.add(new Job(jobId, process, command));

        System.out.println("[" + jobId + "] " + process.pid());
    }

    private static void runJobs(Redirection redirection) throws Exception {

        reapFinishedJobs();

        int n = JOBS.size();

        for (int i = 0; i < n; i++) {

            Job job = JOBS.get(i);

            String marker = " ";

            if (i == n - 1) {
                marker = "+";
            } else if (i == n - 2) {
                marker = "-";
            }

            if (job.done) {
                writeStdout(
                        redirection.outputFile,
                        redirection.outputAppend,
                        String.format(
                                "[%d]%s  %-24s%s%n",
                                job.id,
                                marker,
                                "Done",
                                job.command));
            } else {
                writeStdout(
                        redirection.outputFile,
                        redirection.outputAppend,
                        String.format(
                                "[%d]%s  %-24s%s &%n",
                                job.id,
                                marker,
                                "Running",
                                job.command));
            }
        }

        // Remove all completed jobs after this listing so the next
        // `jobs` call recalculates markers based on the jobs that remain.
        JOBS.removeIf(job -> job.done);
    }

    private static void runPipeline(
            List<String> parts,
            Redirection redirection,
            boolean background,
            String originalCommand) throws Exception {

        List<List<String>> commands = splitPipeline(parts);

        boolean allExternal = true;
        for (List<String> cmd : commands) {
            if (cmd.isEmpty() || isPipelineBuiltin(cmd.get(0))) {
                allExternal = false;
                break;
            }
        }

        if (allExternal) {
            runExternalPipeline(commands, redirection, background, originalCommand);
            return;
        }

        Runnable pipelineRunner = () -> {
            try {
                byte[] input = new byte[0];

                for (int i = 0; i < commands.size(); i++) {
                    boolean last = i == commands.size() - 1;
                    input = runPipelineCommand(
                            commands.get(i),
                            input,
                            last,
                            redirection);
                }
            } catch (Exception e) {
                try {
                    writeStderr(
                        redirection.errorFile,
                        redirection.errorAppend,
                        e.getMessage() + System.lineSeparator());
                } catch (Exception ignored) {
                }
            }
        };

        if (background) {
            Thread thread = new Thread(pipelineRunner);
            thread.start();
            return;
        }

        pipelineRunner.run();
    }

    private static void runExternalPipeline(
            List<List<String>> commands,
            Redirection redirection,
            boolean background,
            String originalCommand) throws Exception {

        List<ProcessBuilder> builders = new ArrayList<>();
        for (int i = 0; i < commands.size(); i++) {
            ProcessBuilder pb = new ProcessBuilder(commands.get(i));
            pb.directory(currentDirectory.toFile());
            
            if (i == 0) {
                pb.redirectInput(ProcessBuilder.Redirect.INHERIT);
            }
            if (i == commands.size() - 1) {
                if (redirection.outputFile != null) {
                    File out = currentDirectory.resolve(redirection.outputFile).toFile();
                    pb.redirectOutput(redirection.outputAppend ? ProcessBuilder.Redirect.appendTo(out) : ProcessBuilder.Redirect.to(out));
                } else {
                    pb.redirectOutput(ProcessBuilder.Redirect.INHERIT);
                }
                if (redirection.errorFile != null) {
                    File err = currentDirectory.resolve(redirection.errorFile).toFile();
                    pb.redirectError(redirection.errorAppend ? ProcessBuilder.Redirect.appendTo(err) : ProcessBuilder.Redirect.to(err));
                } else {
                    pb.redirectError(ProcessBuilder.Redirect.INHERIT);
                }
            } else {
                pb.redirectError(ProcessBuilder.Redirect.INHERIT);
            }
            builders.add(pb);
        }

        List<Process> processes = ProcessBuilder.startPipeline(builders);
        Process lastProcess = processes.get(processes.size() - 1);
        
        if (!background) {
            for (Process p : processes) {
                p.waitFor();
            }
        } else {
            addJob(lastProcess, originalCommand);
        }
    }

    private static List<List<String>> splitPipeline(List<String> parts) {
        List<List<String>> commands = new ArrayList<>();
        List<String> current = new ArrayList<>();

        for (String part : parts) {
            if (part.equals("|")) {
                commands.add(current);
                current = new ArrayList<>();
            } else {
                current.add(part);
            }
        }

        commands.add(current);
        return commands;
    }

    private static byte[] runPipelineCommand(
            List<String> command,
            byte[] input,
            boolean last,
            Redirection redirection) throws Exception {

        if (command.isEmpty()) {
            return new byte[0];
        }

        if (isPipelineBuiltin(command.get(0))) {
            byte[] output = runBuiltinForPipeline(command, input);

            if (last) {
                writePipelineOutput(output, redirection);
            }

            return output;
        }

        ProcessBuilder pb = new ProcessBuilder(command);
        pb.directory(currentDirectory.toFile());

        if (redirection.errorFile != null) {
            File err = currentDirectory.resolve(redirection.errorFile).toFile();
            pb.redirectError(redirection.errorAppend
                    ? ProcessBuilder.Redirect.appendTo(err)
                    : ProcessBuilder.Redirect.to(err));
        } else {
            pb.redirectError(ProcessBuilder.Redirect.INHERIT);
        }

        Process process = pb.start();

        try (var stdin = process.getOutputStream()) {
            stdin.write(input);
        }

        ByteArrayOutputStream out = new ByteArrayOutputStream();

        try (InputStream stdout = process.getInputStream()) {
            stdout.transferTo(out);
        }

        process.waitFor();
        byte[] output = out.toByteArray();

        if (last) {
            writePipelineOutput(output, redirection);
        }

        return output;
    }

    private static boolean isPipelineBuiltin(String command) {
        return command.equals("echo")
                || command.equals("pwd")
                || command.equals("type")
                || command.equals("jobs")
                || command.equals("history")
                || command.equals("declare");
    }

    private static byte[] runBuiltinForPipeline(
            List<String> command,
            byte[] input) throws Exception {

        String name = command.get(0);

        if (name.equals("echo")) {
            return (String.join(" ", command.subList(1, command.size()))
                    + System.lineSeparator()).getBytes();
        }

        if (name.equals("history")) {
            if (command.size() >= 3 && command.get(1).equals("-r")) {
                String filePath = command.get(2);
                Path path = currentDirectory.resolve(filePath);
                if (Files.exists(path)) {
                    List<String> lines = Files.readAllLines(path);
                    for (String line : lines) {
                        if (!line.trim().isEmpty()) {
                            HISTORY.add(line);
                        }
                    }
                }
                return new byte[0];
            }

            if (command.size() >= 3 && command.get(1).equals("-w")) {
                String filePath = command.get(2);
                Path path = currentDirectory.resolve(filePath);
                Files.write(path, HISTORY, StandardOpenOption.CREATE, StandardOpenOption.TRUNCATE_EXISTING);
                lastAppendedHistoryIndex = HISTORY.size();
                return new byte[0];
            }

            if (command.size() >= 3 && command.get(1).equals("-a")) {
                String filePath = command.get(2);
                Path path = currentDirectory.resolve(filePath);
                List<String> newHistory = HISTORY.subList(lastAppendedHistoryIndex, HISTORY.size());
                Files.write(path, newHistory, StandardOpenOption.CREATE, StandardOpenOption.APPEND);
                lastAppendedHistoryIndex = HISTORY.size();
                return new byte[0];
            }

            int limit = HISTORY.size();
            if (command.size() > 1) {
                try {
                    limit = Integer.parseInt(command.get(1));
                } catch (NumberFormatException e) {
                    // ignore
                }
            }
            int start = Math.max(0, HISTORY.size() - limit);
            StringBuilder sb = new StringBuilder();
            for (int i = start; i < HISTORY.size(); i++) {
                String line = String.format("   %d  %s" + System.lineSeparator(), i + 1, HISTORY.get(i));
                sb.append(line);
            }
            return sb.toString().getBytes();
        }

        if (name.equals("pwd")) {
            return (currentDirectory + System.lineSeparator()).getBytes();
        }

        if (name.equals("type")) {
            if (command.size() < 2) {
                return new byte[0];
            }

            String target = command.get(1);

            if (BUILTINS.contains(target)) {
                return (target + " is a shell builtin"
                        + System.lineSeparator()).getBytes();
            }

            Path executable = findExecutable(target);

            if (executable != null) {
                return (target + " is " + executable.toAbsolutePath()
                        + System.lineSeparator()).getBytes();
            }

            return (target + ": not found"
                    + System.lineSeparator()).getBytes();
        }

        if (name.equals("declare")) {
            StringBuilder sb = new StringBuilder();
            if (command.size() >= 3 && command.get(1).equals("-p")) {
                for (int i = 2; i < command.size(); i++) {
                    String varName = command.get(i);
                    if (VARIABLES.containsKey(varName)) {
                        sb.append("declare -- ").append(varName).append("=\"").append(VARIABLES.get(varName)).append("\"").append(System.lineSeparator());
                    } else {
                        sb.append("declare: ").append(varName).append(": not found").append(System.lineSeparator());
                    }
                }
            } else {
                for (int i = 1; i < command.size(); i++) {
                    String arg = command.get(i);
                    int eqIndex = arg.indexOf('=');
                    if (eqIndex != -1) {
                        String varName = arg.substring(0, eqIndex);
                        if (isValidIdentifier(varName)) {
                            String value = arg.substring(eqIndex + 1);
                            VARIABLES.put(varName, value);
                        } else {
                            sb.append("declare: `").append(arg).append("': not a valid identifier").append(System.lineSeparator());
                        }
                    } else {
                        if (!isValidIdentifier(arg)) {
                            sb.append("declare: `").append(arg).append("': not a valid identifier").append(System.lineSeparator());
                        }
                    }
                }
            }
            return sb.toString().getBytes();
        }

        return input;
    }

    private static void writePipelineOutput(
            byte[] output,
            Redirection redirection) throws Exception {

        String content = new String(output);
        writeStdout(
                redirection.outputFile,
                redirection.outputAppend,
                content);
    }

    private static void enableRawMode() {
        try {
            Process process = new ProcessBuilder(
                    "sh",
                    "-c",
                    "[ -t 0 ] && stty -icanon -echo min 1 time 0")
                    .inheritIO()
                    .start();

            rawModeEnabled = process.waitFor() == 0;
        } catch (Exception ignored) {
        }
    }

    private static void restoreTerminal() {
        if (!rawModeEnabled) {
            return;
        }

        try {
            new ProcessBuilder("sh", "-c", "stty sane")
                    .inheritIO()
                    .start()
                    .waitFor();
        } catch (Exception ignored) {
        }
    }

    private static String terminalLineSeparator() {
        return rawModeEnabled ? "\r\n" : System.lineSeparator();
    }

    private static String readLine() throws Exception {
        InputStream in = System.in;
        StringBuilder line = new StringBuilder();
        int historyIndex = HISTORY.size();

        while (true) {
            int value = in.read();

            if (value == -1) {
                if (line.length() == 0) {
                    return null;
                }
                return line.toString();
            }

            char c = (char) value;

            if (c == 27) {
                int next1 = in.read();
                int next2 = in.read();
                if (next1 == '[' && next2 == 'A') {
                    if (historyIndex > 0) {
                        for (int i = 0; i < line.length(); i++) {
                            System.out.print("\b \b");
                        }
                        historyIndex--;
                        line.setLength(0);
                        line.append(HISTORY.get(historyIndex));
                        System.out.print(line.toString());
                        System.out.flush();
                    }
                } else if (next1 == '[' && next2 == 'B') {
                    if (historyIndex < HISTORY.size()) {
                        for (int i = 0; i < line.length(); i++) {
                            System.out.print("\b \b");
                        }
                        historyIndex++;
                        line.setLength(0);
                        if (historyIndex < HISTORY.size()) {
                            line.append(HISTORY.get(historyIndex));
                        }
                        System.out.print(line.toString());
                        System.out.flush();
                    }
                }
                continue;
            }

            if (c == '\n' || c == '\r') {
                if (rawModeEnabled) {
                    System.out.print(terminalLineSeparator());
                }
                lastTabCompletedNothing = false;
                return line.toString();
            }

            if (c == '\t') {
                handleTab(line);
                continue;
            }

            if (c == 127 || c == '\b') {
                if (line.length() > 0) {
                    line.deleteCharAt(line.length() - 1);
                    if (rawModeEnabled) {
                        System.out.print("\b \b");
                        System.out.flush();
                    }
                }
                lastTabCompletedNothing = false;
                continue;
            }

            line.append(c);
            if (rawModeEnabled) {
                System.out.print(c);
                System.out.flush();
            }
            lastTabCompletedNothing = false;
        }
    }

    private static void handleTab(StringBuilder line) {
        CompletionResult result = getCompletion(line.toString());

        if (result.matches.isEmpty()) {
            System.out.print('\007');
            System.out.flush();
            lastTabCompletedNothing = true;
            return;
        }

        if (result.replacement != null) {
            replaceCurrentWord(line, result.replacement, result.addSpace);
            lastTabCompletedNothing = false;
            return;
        }

        if (lastTabCompletedNothing) {
            System.out.print(terminalLineSeparator());
            System.out.print(String.join("  ", result.matches));
            System.out.print(terminalLineSeparator());
            System.out.print(PROMPT + line);
        } else {
            System.out.print('\007');
        }

        System.out.flush();
        lastTabCompletedNothing = true;
    }

    private static CompletionResult getCompletion(String line) {
        int wordStart = findCurrentWordStart(line);
        String prefix = line.substring(wordStart);
        boolean commandPosition = isCommandPosition(line, wordStart);
        List<String> matches;

        if (commandPosition) {
            matches = commandMatches(prefix);
        } else {
            matches = argumentMatches(line, prefix);
        }

        if (matches.isEmpty()) {
            return new CompletionResult(null, matches, false);
        }

        if (matches.size() == 1) {
            String match = matches.get(0);
            return new CompletionResult(
                    match,
                    matches,
                    !match.endsWith("/"));
        }

        String commonPrefix = commonPrefix(matches);

        if (commonPrefix.length() > prefix.length()) {
            return new CompletionResult(commonPrefix, matches, false);
        }

        return new CompletionResult(null, matches, false);
    }

    private static int findCurrentWordStart(String line) {
        int index = line.length() - 1;

        while (index >= 0
                && !Character.isWhitespace(line.charAt(index))) {
            index--;
        }

        return index + 1;
    }

    private static boolean isCommandPosition(String line, int wordStart) {
        return line.substring(0, wordStart).trim().isEmpty();
    }

    private static List<String> commandMatches(String prefix) {
        Set<String> matches = new LinkedHashSet<>();

        for (String builtin : BUILTINS) {
            if (builtin.startsWith(prefix)) {
                matches.add(builtin);
            }
        }

        matches.addAll(findExecutableNames(prefix));

        List<String> result = new ArrayList<>(matches);
        Collections.sort(result);
        return result;
    }

    private static List<String> argumentMatches(String line, String prefix) {
        List<String> parsed = parseCommand(line);

        if (!parsed.isEmpty()
                && PROGRAMMABLE_COMPLETIONS.containsKey(parsed.get(0))) {
            List<String> matches = new ArrayList<>();

            String command = parsed.get(0);
            CompletionSpec spec = PROGRAMMABLE_COMPLETIONS.get(command);

            if (spec.option.equals("-C")) {
                return commandCompletionFromProgram(
                        spec,
                        line,
                        prefix,
                        command,
                        parsed);
            }

            for (String word : spec.words) {
                if (word.startsWith(prefix)) {
                    matches.add(word);
                }
            }

            Collections.sort(matches);
            return matches;
        }

        return filenameMatches(prefix);
    }

    private static List<String> commandCompletionFromProgram(
            CompletionSpec spec,
            String line,
            String prefix,
            String command,
            List<String> parsed) {

        List<String> matches = new ArrayList<>();
        String previous = parsed.size() >= 2
                ? parsed.get(parsed.size() - 2)
                : "";

        try {
            ProcessBuilder pb = new ProcessBuilder(
                    spec.completerCommand,
                    command,
                    prefix,
                    previous);

            pb.directory(currentDirectory.toFile());
            pb.environment().put("COMP_LINE", line);
            pb.environment().put("COMP_POINT", String.valueOf(line.length()));
            pb.redirectError(ProcessBuilder.Redirect.DISCARD);

            Process process = pb.start();
            ByteArrayOutputStream out = new ByteArrayOutputStream();

            try (InputStream stdout = process.getInputStream()) {
                stdout.transferTo(out);
            }

            process.waitFor();

            String output = out.toString();

            for (String candidate : output.split("\\R")) {
                if (!candidate.isEmpty() && candidate.startsWith(prefix)) {
                    matches.add(candidate);
                }
            }
        } catch (Exception ignored) {
        }

        Collections.sort(matches);
        return matches;
    }

    private static List<String> filenameMatches(String prefix) {
        Path baseDirectory = currentDirectory;
        String filePrefix = prefix;
        String displayPrefix = "";

        int slash = prefix.lastIndexOf('/');

        if (slash >= 0) {
            String directoryPart = prefix.substring(0, slash + 1);
            filePrefix = prefix.substring(slash + 1);
            displayPrefix = directoryPart;

            Path directoryPath = Paths.get(directoryPart);

            if (directoryPath.isAbsolute()) {
                baseDirectory = directoryPath.normalize();
            } else {
                baseDirectory = currentDirectory.resolve(directoryPath)
                        .normalize();
            }
        }

        List<String> matches = new ArrayList<>();

        if (!Files.isDirectory(baseDirectory)) {
            return matches;
        }

        try (DirectoryStream<Path> stream = Files.newDirectoryStream(baseDirectory)) {
            for (Path entry : stream) {
                String name = entry.getFileName().toString();

                if (name.startsWith(filePrefix)) {
                    if (Files.isDirectory(entry)) {
                        matches.add(displayPrefix + name + "/");
                    } else {
                        matches.add(displayPrefix + name);
                    }
                }
            }
        } catch (IOException ignored) {
        }

        Collections.sort(matches);
        return matches;
    }

    private static String commonPrefix(List<String> matches) {
        String prefix = matches.get(0);

        for (String match : matches) {
            while (!match.startsWith(prefix)) {
                prefix = prefix.substring(0, prefix.length() - 1);
            }
        }

        return prefix;
    }

    private static void replaceCurrentWord(
            StringBuilder line,
            String replacement,
            boolean addSpace) {

        int start = findCurrentWordStart(line.toString());
        String oldWord = line.substring(start);
        String suffix = addSpace ? " " : "";
        String newWord = replacement + suffix;

        line.replace(start, line.length(), newWord);
        System.out.print(newWord.substring(oldWord.length()));
        System.out.flush();
    }

    public static void main(String[] args) throws Exception {
        Runtime.getRuntime().addShutdownHook(new Thread(Main::restoreTerminal));
        enableRawMode();

        String histFile = System.getenv("HISTFILE");
        if (histFile != null) {
            Path histPath = Paths.get(histFile);
            if (Files.exists(histPath)) {
                try {
                    List<String> lines = Files.readAllLines(histPath);
                    for (String line : lines) {
                        if (!line.trim().isEmpty()) {
                            HISTORY.add(line);
                        }
                    }
                    lastAppendedHistoryIndex = HISTORY.size();
                } catch (Exception e) {
                    // ignore
                }
            }
        }

        while (true) {
            checkAndPrintFinishedJobs();
            System.out.print(PROMPT);
            System.out.flush();

            String input = readLine();

            if (input == null) {
                break;
            }

            if (!input.trim().isEmpty()) {
                HISTORY.add(input);
            }

            executeCommand(input);
        }

        saveHistoryToFile();
        restoreTerminal();
    }

    private static void saveHistoryToFile() {
        String histFile = System.getenv("HISTFILE");
        if (histFile != null) {
            try {
                Path path = Paths.get(histFile);
                List<String> newHistory = HISTORY.subList(lastAppendedHistoryIndex, HISTORY.size());
                if (!newHistory.isEmpty()) {
                    Files.write(path, newHistory, StandardOpenOption.CREATE, StandardOpenOption.APPEND);
                    lastAppendedHistoryIndex = HISTORY.size();
                }
            } catch (Exception e) {
                // ignore
            }
        }
    }
    private static boolean isValidIdentifier(String s) {
        if (s == null || s.isEmpty()) return false;
        char first = s.charAt(0);
        if (!Character.isLetter(first) && first != '_') return false;
        for (int i = 1; i < s.length(); i++) {
            char c = s.charAt(i);
            if (!Character.isLetterOrDigit(c) && c != '_') return false;
        }
        return true;
    }
}
