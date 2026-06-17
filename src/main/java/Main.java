import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Scanner;

public class Main {

    public static void main(String[] args) throws Exception {
        Scanner scanner = new Scanner(System.in);
        String currentDir = System.getProperty("user.dir");

        while (true) {
            System.out.print("$ ");
            String input = scanner.nextLine();

            List<String> tokens = parseTokens(input);
            if (tokens.isEmpty()) {
                continue;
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
                continue;
            }

            String cmd = cmdTokens.get(0);

            if (cmd.equals("exit")) {
                break;

            } else if (cmd.equals("pwd")) {
                String out = currentDir + System.lineSeparator();
                writeBuiltinOut(out, stdoutFile, stdoutAppend, currentDir);
                // If stderr is redirected, ensure file exists even if nothing written
                createEmptyIfNeeded(stderrFile, currentDir);

            } else if (cmd.equals("cd")) {
                String arg = cmdTokens.size() >= 2 ? cmdTokens.get(1) : "";
                if (arg.isEmpty()) {
                    createEmptyIfNeeded(stderrFile, currentDir);
                    continue;
                }

                String pathToUse;
                if (arg.equals("~")) {
                    String home = System.getenv("HOME");
                    if (home == null || home.isEmpty()) {
                        createEmptyIfNeeded(stderrFile, currentDir);
                        continue;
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

                // echo always writes to stdout (overwrite or append)
                writeBuiltinOut(out, stdoutFile, stdoutAppend, currentDir);
                // For echo, stderr is not used, but file must exist if 2>/2>> present
                createEmptyIfNeeded(stderrFile, currentDir);

            } else if (cmd.equals("type")) {
                if (cmdTokens.size() < 2) {
                    createEmptyIfNeeded(stderrFile, currentDir);
                    continue;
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
                    // Shell-level error, print to stdout as in earlier stages
                    System.out.println(input + ": command not found");
                    // Still ensure stderr file exists if redirected
                    createEmptyIfNeeded(stderrFile, currentDir);
                }
            }
        }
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