import java.io.BufferedReader;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

public class Main {

    private static String currentDir;
    private static final String[] BUILTIN_COMPLETE = new String[]{"echo", "exit"};

    // State to detect first vs second Tab for multiple matches
    private static String lastCompletionPrefix = null;
    private static List<String> lastMatches = new ArrayList<>();
    private static boolean lastHadMultiple = false;

    public static void main(String[] args) throws Exception {
        currentDir = System.getProperty("user.dir");

        setTerminalRawMode();

        BufferedReader reader = new BufferedReader(new InputStreamReader(System.in));
        StringBuilder lineBuf = new StringBuilder();

        System.out.print("$ ");

        while (true) {
            int ch = reader.read();
            if (ch == -1) {
                break; // EOF
            }

            char c = (char) ch;

            if (c == '\n' || c == '\r') {
                // Enter pressed
                System.out.print("\r\n");
                String input = lineBuf.toString();
                lineBuf.setLength(0);

                // Reset completion state on Enter
                lastCompletionPrefix = null;
                lastMatches.clear();
                lastHadMultiple = false;

                if (!input.isEmpty()) {
                    boolean shouldExit = executeCommand(input);
                    if (shouldExit) {
                        break;
                    }
                }

                System.out.print("$ ");
            } else if (c == '\t') {
                // Tab: completion (builtins + executables, including multiple matches)
                handleTab(lineBuf);
            } else if (c == 127 || c == 8) {
                // Backspace handling
                if (lineBuf.length() > 0) {
                    lineBuf.setLength(lineBuf.length() - 1);
                    System.out.print("\b \b");
                }
                // Reset completion state when user edits prefix
                lastCompletionPrefix = null;
                lastMatches.clear();
                lastHadMultiple = false;
            } else {
                // Normal char
                lineBuf.append(c);
                System.out.print(c);
                // Reset completion state when user types further
                lastCompletionPrefix = null;
                lastMatches.clear();
                lastHadMultiple = false;
            }
        }
    }

    private static void setTerminalRawMode() {
        String[] cmd = {"/bin/sh", "-c", "stty -echo -icanon min 1 < /dev/tty"};
        try {
            Process p = Runtime.getRuntime().exec(cmd);
            p.waitFor();
        } catch (Exception e) {
            // ignore in this environment
        }
    }

    private static void handleTab(StringBuilder lineBuf) {
        String line = lineBuf.toString();

        // Extract first word as command prefix; rest is suffix (arguments)
        int firstSpace = line.indexOf(' ');
        String prefix = (firstSpace == -1) ? line : line.substring(0, firstSpace);
        String suffix = (firstSpace == -1) ? "" : line.substring(firstSpace); // includes leading space

        if (prefix.isEmpty()) {
            System.out.print('\u0007');
            return;
        }

        // Recalculate matches every time
        CompletionResult result = completeCommand(prefix);
        List<String> matches = result.matches;
        String singleCompletion = result.singleCompletion;
        boolean isBuiltinSingle = result.isBuiltinSingle;

        if (matches.isEmpty()) {
            // No matches => bell, keep line
            System.out.print('\u0007');
            lastCompletionPrefix = null;
            lastMatches.clear();
            lastHadMultiple = false;
            return;
        }

        if (singleCompletion != null) {
            // Single match: complete immediately
            // For builtins, we should replace only the command word and preserve any existing suffix (arguments).
            String completedLine;
            if (isBuiltinSingle) {
                // Keep suffix including its leading space (if any), but ensure a space after the command.
                String trimmedSuffix = suffix.trim();
                if (trimmedSuffix.isEmpty()) {
                    completedLine = singleCompletion + " ";
                } else {
                    completedLine = singleCompletion + " " + trimmedSuffix;
                }
            } else {
                // Executable: same behavior – replace prefix, keep args, and ensure trailing space if no args yet.
                String trimmedSuffix = suffix.trim();
                if (trimmedSuffix.isEmpty()) {
                    completedLine = singleCompletion + " ";
                } else {
                    completedLine = singleCompletion + " " + trimmedSuffix;
                }
            }

            if (!completedLine.equals(line)) {
                System.out.print("\r$ " + completedLine);
                lineBuf.setLength(0);
                lineBuf.append(completedLine);
            }

            // Reset state (next Tab is fresh)
            lastCompletionPrefix = null;
            lastMatches.clear();
            lastHadMultiple = false;
            return;
        }

        // Multiple matches
        if (!prefix.equals(lastCompletionPrefix) || !lastHadMultiple) {
            // First Tab for this prefix with multiple matches: bell only
            System.out.print('\u0007');
            lastCompletionPrefix = prefix;
            lastMatches = matches;
            lastHadMultiple = true;
            return;
        }

        // Second Tab with same prefix and multiple matches:
        // print all matches on a new line, then reprint prompt + original input.
        System.out.print("\r\n");

        // Alphabetical order, separated by at least one space (two spaces for readability)
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < matches.size(); i++) {
            if (i > 0) sb.append("  ");
            sb.append(matches.get(i));
        }
        System.out.println(sb.toString());

        // Show prompt again with original input preserved
        String restoredLine = prefix + suffix;
        System.out.print("$ " + restoredLine);
        lineBuf.setLength(0);
        lineBuf.append(restoredLine);

        // Keep lastCompletionPrefix and lastMatches; behavior matches spec for this stage.
    }

    private static class CompletionResult {
        String singleCompletion;
        List<String> matches;
        boolean isBuiltinSingle;

        CompletionResult(String singleCompletion, boolean isBuiltinSingle, List<String> matches) {
            this.singleCompletion = singleCompletion;
            this.isBuiltinSingle = isBuiltinSingle;
            this.matches = matches;
        }
    }

    // Completion logic:
    // - Check builtins first.
    // - Then executables in PATH.
    // - If exactly one total match => singleCompletion (+ whether it was builtin).
    // - If multiple => matches list.
    private static CompletionResult completeCommand(String prefix) {
        List<String> allMatches = new ArrayList<>();
        String builtinSingle = null;

        // Builtin matches
        for (String builtin : BUILTIN_COMPLETE) {
            if (builtin.startsWith(prefix)) {
                allMatches.add(builtin);
            }
        }
        if (allMatches.size() == 1) {
            builtinSingle = allMatches.get(0);
        }

        // Executable matches
        List<String> exeMatches = findExecutableMatches(prefix);
        allMatches.addAll(exeMatches);

        if (allMatches.isEmpty()) {
            return new CompletionResult(null, false, allMatches);
        }

        Collections.sort(allMatches);

        if (allMatches.size() == 1) {
            String only = allMatches.get(0);
            boolean isBuiltin = false;
            for (String b : BUILTIN_COMPLETE) {
                if (b.equals(only)) {
                    isBuiltin = true;
                    break;
                }
            }
            return new CompletionResult(only, isBuiltin, allMatches);
        }

        // Multiple matches
        return new CompletionResult(null, false, allMatches);
    }

    // Find executable names in PATH that start with given prefix
    private static List<String> findExecutableMatches(String prefix) {
        List<String> matches = new ArrayList<>();
        String pathEnv = System.getenv("PATH");
        if (pathEnv == null || pathEnv.isEmpty()) {
            return matches;
        }

        String[] dirs = pathEnv.split(File.pathSeparator);
        for (String dir : dirs) {
            if (dir.isEmpty()) continue;
            File d = new File(dir);
            if (!d.exists() || !d.isDirectory()) continue;

            File[] files = d.listFiles();
            if (files == null) continue;

            for (File f : files) {
                String name = f.getName();
                if (!name.startsWith(prefix)) {
                    continue;
                }
                if (f.isFile() && f.canExecute()) {
                    matches.add(name);
                }
            }
        }

        return matches;
    }

    private static boolean executeCommand(String input) throws Exception {
        List<String> tokens = parseTokens(input);
        if (tokens.isEmpty()) {
            return false;
        }

        // Redirections: >, 1>, >>, 1>>, 2>, 2>>
        String stdoutFile = null;
        boolean stdoutAppend = false;
        String stderrFile = null;
        boolean stderrAppend = false;
        List<String> cmdTokens = new ArrayList<>();

        for (int i = 0; i < tokens.size(); i++) {
            String t = tokens.get(i);

            if (t.equals(">") || t.equals("1>")) {
                if (i + 1 < tokens.size()) {
                    stdoutFile = tokens.get(i + 1);
                    stdoutAppend = false;
                }
                i++;
            } else if (t.equals(">>") || t.equals("1>>")) {
                if (i + 1 < tokens.size()) {
                    stdoutFile = tokens.get(i + 1);
                    stdoutAppend = true;
                }
                i++;
            } else if (t.equals("2>")) {
                if (i + 1 < tokens.size()) {
                    stderrFile = tokens.get(i + 1);
                    stderrAppend = false;
                }
                i++;
            } else if (t.equals("2>>")) {
                if (i + 1 < tokens.size()) {
                    stderrFile = tokens.get(i + 1);
                    stderrAppend = true;
                }
                i++;
            } else {
                cmdTokens.add(t);
            }
        }

        if (cmdTokens.isEmpty()) {
            return false;
        }

        String cmd = cmdTokens.get(0);

        if (cmd.equals("exit")) {
            return true;

        } else if (cmd.equals("pwd")) {
            String out = currentDir + System.lineSeparator();
            writeBuiltinOut(out, stdoutFile, stdoutAppend, currentDir);
            createEmptyIfNeeded(stderrFile, currentDir);

        } else if (cmd.equals("cd")) {
            String arg = cmdTokens.size() >= 2 ? cmdTokens.get(1) : "";
            if (arg.isEmpty()) {
                createEmptyIfNeeded(stderrFile, currentDir);
                return false;
            }

            String pathToUse;
            if (arg.equals("~")) {
                String home = System.getenv("HOME");
                if (home == null || home.isEmpty()) {
                    createEmptyIfNeeded(stderrFile, currentDir);
                    return false;
                }
                pathToUse = home;
            } else {
                pathToUse = arg;
            }

            File target = new File(pathToUse);
            if (!target.isAbsolute()) {
                target = new File(currentDir, pathToUse);
            }

            if (target.exists() && target.isDirectory()) {
                currentDir = target.getCanonicalPath();
                createEmptyIfNeeded(stderrFile, currentDir);
            } else {
                String err = "cd: " + arg + ": No such file or directory" + System.lineSeparator();
                writeBuiltinErr(err, stderrFile, stderrAppend, currentDir);
            }

        } else if (cmd.equals("echo")) {
            StringBuilder sb = new StringBuilder();
            for (int i = 1; i < cmdTokens.size(); i++) {
                if (i > 1) sb.append(" ");
                sb.append(cmdTokens.get(i));
            }
            String out = sb.toString() + System.lineSeparator();

            writeBuiltinOut(out, stdoutFile, stdoutAppend, currentDir);
            createEmptyIfNeeded(stderrFile, currentDir);

        } else if (cmd.equals("type")) {
            if (cmdTokens.size() < 2) {
                createEmptyIfNeeded(stderrFile, currentDir);
                return false;
            }
            String name = cmdTokens.get(1);
            String out;

            if (name.equals("echo") || name.equals("exit") ||
                name.equals("type") || name.equals("pwd") ||
                name.equals("cd")) {
                out = name + " is a shell builtin" + System.lineSeparator();
            } else {
                String pathEnv = System.getenv("PATH");
                boolean found = false;
                StringBuilder sb = new StringBuilder();

                if (pathEnv != null) {
                    String[] dirs = pathEnv.split(File.pathSeparator);
                    for (String dir : dirs) {
                        File f = new File(dir, name);
                        if (f.exists() && f.canExecute()) {
                            sb.append(name).append(" is ")
                              .append(f.getPath()).append(System.lineSeparator());
                            found = true;
                            break;
                        }
                    }
                }

                if (!found) {
                    sb.append(name).append(": not found")
                      .append(System.lineSeparator());
                }

                out = sb.toString();
            }

            writeBuiltinOut(out, stdoutFile, stdoutAppend, currentDir);
            createEmptyIfNeeded(stderrFile, currentDir);

        } else {
            // External command
            ProcessBuilder pb = new ProcessBuilder(cmdTokens);
            pb.directory(new File(currentDir));

            File stdout = stdoutFile != null ? resolvePath(currentDir, stdoutFile) : null;
            File stderr = stderrFile != null ? resolvePath(currentDir, stderrFile) : null;

            if (stdout != null) {
                if (stdoutAppend) {
                    pb.redirectOutput(ProcessBuilder.Redirect.appendTo(stdout));
                } else {
                    pb.redirectOutput(stdout);
                }
            } else {
                pb.redirectOutput(ProcessBuilder.Redirect.INHERIT);
            }

            if (stderr != null) {
                if (stderrAppend) {
                    pb.redirectError(ProcessBuilder.Redirect.appendTo(stderr));
                } else {
                    pb.redirectError(stderr);
                }
            } else {
                pb.redirectError(ProcessBuilder.Redirect.INHERIT);
            }

            try {
                Process p = pb.start();
                p.waitFor();
            } catch (IOException e) {
                System.out.println(input + ": command not found");
                createEmptyIfNeeded(stderrFile, currentDir);
            }
        }

        return false;
    }

    // Builtin stdout (supports overwrite vs append)
    private static void writeBuiltinOut(String data, String stdoutFile, boolean append, String currentDir) {
        if (stdoutFile == null) {
            System.out.print(data);
        } else {
            File outFile = resolvePath(currentDir, stdoutFile);
            try (FileOutputStream fos = new FileOutputStream(outFile, append)) {
                fos.write(data.getBytes(StandardCharsets.UTF_8));
            } catch (IOException e) {
                // ignore for challenge
            }
        }
    }

    // Builtin stderr (supports overwrite vs append)
    private static void writeBuiltinErr(String data, String stderrFile, boolean append, String currentDir) {
        if (stderrFile == null) {
            System.err.print(data);
        } else {
            File errFile = resolvePath(currentDir, stderrFile);
            try (FileOutputStream fos = new FileOutputStream(errFile, append)) {
                fos.write(data.getBytes(StandardCharsets.UTF_8));
            } catch (IOException e) {
                // ignore for challenge
            }
        }
    }

    // Ensure file for 2> / 2>> exists even if nothing is written
    private static void createEmptyIfNeeded(String stderrFile, String currentDir) {
        if (stderrFile == null) return;
        File f = resolvePath(currentDir, stderrFile);
        if (f.exists()) return;
        try (FileOutputStream fos = new FileOutputStream(f, false)) {
            // create empty file
        } catch (IOException e) {
            // ignore
        }
    }

    private static File resolvePath(String currentDir, String path) {
        File f = new File(path);
        if (!f.isAbsolute()) {
            f = new File(currentDir, path);
        }
        return f;
    }

    // Tokenizer with quotes + backslash rules
    private static List<String> parseTokens(String line) {
        List<String> tokens = new ArrayList<>();
        StringBuilder current = new StringBuilder();
        boolean inSingle = false;
        boolean inDouble = false;

        for (int i = 0; i < line.length(); i++) {
            char c = line.charAt(i);

            if (inSingle) {
                if (c == '\'') {
                    inSingle = false;
                } else {
                    current.append(c);
                }
            } else if (inDouble) {
                if (c == '"') {
                    inDouble = false;
                } else if (c == '\\') {
                    if (i + 1 < line.length()) {
                        char next = line.charAt(i + 1);
                        if (next == '"' || next == '\\') {
                            current.append(next);
                            i++;
                        } else {
                            current.append('\\');
                        }
                    } else {
                        current.append('\\');
                    }
                } else {
                    current.append(c);
                }
            } else {
                if (c == '\\') {
                    if (i + 1 < line.length()) {
                        char next = line.charAt(++i);
                        current.append(next);
                    }
                } else if (c == '\'') {
                    inSingle = true;
                } else if (c == '"') {
                    inDouble = true;
                } else if (Character.isWhitespace(c)) {
                    if (current.length() > 0) {
                        tokens.add(current.toString());
                        current.setLength(0);
                    }
                } else {
                    current.append(c);
                }
            }
        }

        if (current.length() > 0) {
            tokens.add(current.toString());
        }

        return tokens;
    }
}