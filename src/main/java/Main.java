import java.io.BufferedReader;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

public class Main {

    private static String currentDir;
    private static final String[] BUILTIN_COMPLETE = new String[]{"echo", "exit"};

    private static String lastCompletionPrefix = null;
    private static boolean lastHadMultiple = false;

    public static void main(String[] args) throws Exception {
        currentDir = System.getProperty("user.dir");
        setTerminalRawMode();

        BufferedReader reader = new BufferedReader(new InputStreamReader(System.in));
        StringBuilder lineBuf = new StringBuilder();

        System.out.print("$ ");

        while (true) {
            int ch = reader.read();
            if (ch == -1) break;

            char c = (char) ch;

            if (c == '\n' || c == '\r') {
                System.out.print("\r\n");
                String input = lineBuf.toString();
                lineBuf.setLength(0);

                lastCompletionPrefix = null;
                lastHadMultiple = false;

                if (!input.isEmpty()) {
                    boolean shouldExit = executeCommand(input);
                    if (shouldExit) break;
                }

                System.out.print("$ ");
            } else if (c == '\t') {
                handleTab(lineBuf);
            } else if (c == 127 || c == 8) {
                if (lineBuf.length() > 0) {
                    lineBuf.setLength(lineBuf.length() - 1);
                    System.out.print("\b \b");
                }
                lastCompletionPrefix = null;
                lastHadMultiple = false;
            } else {
                lineBuf.append(c);
                System.out.print(c);
                lastCompletionPrefix = null;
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
        }
    }

    // ================= COMPLETION (command + filename, nested dirs) =================

    private static void handleTab(StringBuilder lineBuf) {
        String line = lineBuf.toString();

        // 1) Filename completion on last argument (supports nested paths, dirs vs files)
        int lastSpace = line.lastIndexOf(' ');
        String beforeLastArg = lastSpace == -1 ? "" : line.substring(0, lastSpace + 1); // includes space
        String lastArg = lastSpace == -1 ? line : line.substring(lastSpace + 1);

        if (!lastArg.isEmpty()) {
            FileCompletionResult fileRes = tryFilenameCompletion(lastArg);
            if (fileRes != null) {
                String completedToken = fileRes.completedToken;
                String newLine;

                if (fileRes.isDirectory) {
                    // Directory: token already ends with '/', no trailing space.
                    newLine = beforeLastArg + completedToken;
                } else {
                    // File: add trailing space.
                    newLine = beforeLastArg + completedToken + " ";
                }

                System.out.print("\r$ " + newLine);
                lineBuf.setLength(0);
                lineBuf.append(newLine);

                lastCompletionPrefix = null;
                lastHadMultiple = false;
                return;
            }
        }

        // 2) Fallback: command completion on first word (same as earlier stages)
        int firstSpace = line.indexOf(' ');
        String cmdPrefix = (firstSpace == -1) ? line : line.substring(0, firstSpace);
        String cmdSuffix = (firstSpace == -1) ? "" : line.substring(firstSpace);

        if (cmdPrefix.isEmpty()) {
            System.out.print('\u0007');
            return;
        }

        CompletionResult result = completeCommand(cmdPrefix);
        List<String> matches = result.matches;

        if (matches.isEmpty()) {
            System.out.print('\u0007');
            lastCompletionPrefix = null;
            lastHadMultiple = false;
            return;
        }

        String lcp = longestCommonPrefix(matches);

        if (matches.size() == 1) {
            String completed = matches.get(0);
            String rest = cmdSuffix.trim();
            String newLine = rest.isEmpty() ? completed + " " : completed + " " + rest;

            System.out.print("\r$ " + newLine);
            lineBuf.setLength(0);
            lineBuf.append(newLine);

            lastCompletionPrefix = null;
            lastHadMultiple = false;
            return;
        }

        if (lcp.length() > cmdPrefix.length()) {
            String newLine = lcp + cmdSuffix;
            System.out.print("\r$ " + newLine);
            lineBuf.setLength(0);
            lineBuf.append(newLine);

            lastCompletionPrefix = lcp;
            lastHadMultiple = true;
            return;
        }

        if (!cmdPrefix.equals(lastCompletionPrefix) || !lastHadMultiple) {
            System.out.print('\u0007');
            lastCompletionPrefix = cmdPrefix;
            lastHadMultiple = true;
            return;
        }

        System.out.print("\r\n");
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < matches.size(); i++) {
            if (i > 0) sb.append("  ");
            sb.append(matches.get(i));
        }
        System.out.println(sb.toString());

        String restored = cmdPrefix + cmdSuffix;
        System.out.print("$ " + restored);
        lineBuf.setLength(0);
        lineBuf.append(restored);
    }

    // Result for filename completion: token and directory flag
    private static class FileCompletionResult {
        final String completedToken;
        final boolean isDirectory;
        FileCompletionResult(String completedToken, boolean isDirectory) {
            this.completedToken = completedToken;
            this.isDirectory = isDirectory;
        }
    }

    // Single-match filename completion with directory detection and nested paths.
    private static FileCompletionResult tryFilenameCompletion(String token) {
        if (token.isEmpty()) return null;

        String dirPath;
        String prefix;
        String pathPart;
        int slashIdx = token.lastIndexOf('/');

        if (slashIdx == -1) {
            dirPath = currentDir;
            prefix = token;
            pathPart = "";
        } else {
            pathPart = token.substring(0, slashIdx + 1); // includes '/'
            String filePrefix = token.substring(slashIdx + 1);
            File base = new File(currentDir, pathPart);
            dirPath = base.getPath();
            prefix = filePrefix;
        }

        File dir = new File(dirPath);
        File[] files = dir.listFiles();
        if (files == null) return null;

        File match = null;
        for (File f : files) {
            String name = f.getName();
            if (!name.startsWith(prefix)) continue;
            if (match != null) {
                // More than one match: this stage only requires single-match behavior
                return null;
            }
            match = f;
        }

        if (match == null) return null;

        boolean isDir = match.isDirectory();
        String baseName = match.getName();
        String completedToken;

        if (slashIdx == -1) {
            // No leading path
            completedToken = baseName + (isDir ? "/" : "");
        } else {
            // Preserve leading path
            completedToken = pathPart + baseName + (isDir ? "/" : "");
        }

        return new FileCompletionResult(completedToken, isDir);
    }

    private static class CompletionResult {
        List<String> matches;
        CompletionResult(List<String> matches) { this.matches = matches; }
    }

    private static CompletionResult completeCommand(String prefix) {
        Set<String> all = new HashSet<>();

        for (String b : BUILTIN_COMPLETE) {
            if (b.startsWith(prefix)) all.add(b);
        }

        for (String exe : findExecutableMatches(prefix)) {
            all.add(exe);
        }

        List<String> matches = new ArrayList<>(all);
        Collections.sort(matches);
        return new CompletionResult(matches);
    }

    private static String longestCommonPrefix(List<String> strings) {
        if (strings.isEmpty()) return "";
        String prefix = strings.get(0);
        for (int i = 1; i < strings.size(); i++) {
            while (!strings.get(i).startsWith(prefix)) {
                if (prefix.isEmpty()) return "";
                prefix = prefix.substring(0, prefix.length() - 1);
            }
        }
        return prefix;
    }

    private static List<String> findExecutableMatches(String prefix) {
        List<String> matches = new ArrayList<>();
        String pathEnv = System.getenv("PATH");
        if (pathEnv == null || pathEnv.isEmpty()) return matches;

        String[] dirs = pathEnv.split(File.pathSeparator);
        for (String dir : dirs) {
            if (dir.isEmpty()) continue;
            File d = new File(dir);
            if (!d.exists() || !d.isDirectory()) continue;

            File[] files = d.listFiles();
            if (files == null) continue;

            for (File f : files) {
                String name = f.getName();
                if (!name.startsWith(prefix)) continue;
                if (f.isFile() && f.canExecute()) {
                    matches.add(name);
                }
            }
        }
        return matches;
    }

    // ================= EXECUTION / BUILTINS / REDIRECTION =================

    private static boolean executeCommand(String input) throws Exception {
        List<String> tokens = parseTokens(input);
        if (tokens.isEmpty()) return false;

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

        if (cmdTokens.isEmpty()) return false;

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
            if (isBuiltin(name)) {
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
                            sb.append(name).append(" is ").append(f.getPath()).append(System.lineSeparator());
                            found = true;
                            break;
                        }
                    }
                }

                if (!found) {
                    sb.append(name).append(": not found").append(System.lineSeparator());
                }
                out = sb.toString();
            }
            writeBuiltinOut(out, stdoutFile, stdoutAppend, currentDir);
            createEmptyIfNeeded(stderrFile, currentDir);
        } else {
            ProcessBuilder pb = new ProcessBuilder(cmdTokens);
            pb.directory(new File(currentDir));

            File stdout = stdoutFile != null ? resolvePath(currentDir, stdoutFile) : null;
            File stderr = stderrFile != null ? resolvePath(currentDir, stderrFile) : null;

            if (stdout != null) {
                if (stdoutAppend) pb.redirectOutput(ProcessBuilder.Redirect.appendTo(stdout));
                else pb.redirectOutput(stdout);
            } else {
                pb.redirectOutput(ProcessBuilder.Redirect.INHERIT);
            }

            if (stderr != null) {
                if (stderrAppend) pb.redirectError(ProcessBuilder.Redirect.appendTo(stderr));
                else pb.redirectError(stderr);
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

    private static boolean isBuiltin(String name) {
        return name.equals("echo") || name.equals("exit") ||
               name.equals("type") || name.equals("pwd") ||
               name.equals("cd");
    }

    private static void writeBuiltinOut(String data, String stdoutFile, boolean append, String currentDir) {
        if (stdoutFile == null) {
            System.out.print(data);
        } else {
            File outFile = resolvePath(currentDir, stdoutFile);
            try (FileOutputStream fos = new FileOutputStream(outFile, append)) {
                fos.write(data.getBytes(StandardCharsets.UTF_8));
            } catch (IOException e) {
            }
        }
    }

    private static void writeBuiltinErr(String data, String stderrFile, boolean append, String currentDir) {
        if (stderrFile == null) {
            System.err.print(data);
        } else {
            File errFile = resolvePath(currentDir, stderrFile);
            try (FileOutputStream fos = new FileOutputStream(errFile, append)) {
                fos.write(data.getBytes(StandardCharsets.UTF_8));
            } catch (IOException e) {
            }
        }
    }

    private static void createEmptyIfNeeded(String stderrFile, String currentDir) {
        if (stderrFile == null) return;
        File f = resolvePath(currentDir, stderrFile);
        if (f.exists()) return;
        try (FileOutputStream fos = new FileOutputStream(f, false)) {
        } catch (IOException e) {
        }
    }

    private static File resolvePath(String currentDir, String path) {
        File f = new File(path);
        if (!f.isAbsolute()) {
            f = new File(currentDir, path);
        }
        return f;
    }

    // ================= TOKENIZER =================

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