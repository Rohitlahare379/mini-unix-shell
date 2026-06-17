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

            // Detect redirection: ">" or "1>"
            String outputFile = null;
            List<String> cmdTokens = new ArrayList<>();
            for (int i = 0; i < tokens.size(); i++) {
                String t = tokens.get(i);
                if (t.equals(">") || t.equals("1>")) {
                    if (i + 1 < tokens.size()) {
                        outputFile = tokens.get(i + 1);
                    }
                    break;
                } else {
                    cmdTokens.add(t);
                }
            }

            // If we found redirection, cmdTokens already excludes ">" and filename
            if (cmdTokens.isEmpty()) {
                continue;
            }

            String cmd = cmdTokens.get(0);

            if (cmd.equals("exit")) {
                break;

            } else if (cmd.equals("pwd")) {
                String out = currentDir + System.lineSeparator();
                writeOutput(out, outputFile, currentDir);

            } else if (cmd.equals("cd")) {
                String arg = cmdTokens.size() >= 2 ? cmdTokens.get(1) : "";
                if (arg.isEmpty()) {
                    continue;
                }

                String pathToUse;
                if (arg.equals("~")) {
                    String home = System.getenv("HOME");
                    if (home == null || home.isEmpty()) {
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
                } else {
                    String err = "cd: " + arg + ": No such file or directory" + System.lineSeparator();
                    // cd errors should go to stderr, not redirected file
                    System.err.print(err);
                }

            } else if (cmd.equals("echo")) {
                StringBuilder sb = new StringBuilder();
                for (int i = 1; i < cmdTokens.size(); i++) {
                    if (i > 1) sb.append(" ");
                    sb.append(cmdTokens.get(i));
                }
                String out = sb.toString() + System.lineSeparator();
                writeOutput(out, outputFile, currentDir);

            } else if (cmd.equals("type")) {
                if (cmdTokens.size() < 2) {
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

                writeOutput(out, outputFile, currentDir);

            } else {
                // External command
                ProcessBuilder pb = new ProcessBuilder(cmdTokens);
                pb.directory(new File(currentDir));
                pb.redirectError(ProcessBuilder.Redirect.INHERIT); // stderr stays on terminal

                if (outputFile != null) {
                    File outFile = resolvePath(currentDir, outputFile);
                    pb.redirectOutput(outFile);                     // stdout -> file
                    try {
                        Process p = pb.start();
                        p.waitFor();
                    } catch (IOException e) {
                        System.out.println(input + ": command not found");
                    }
                } else {
                    pb.inheritIO();                                // stdout and stderr to terminal
                    try {
                        Process p = pb.start();
                        p.waitFor();
                    } catch (IOException e) {
                        System.out.println(input + ": command not found");
                    }
                }
            }
        }
    }

    // Write builtin output: if outputFile is null, print to stdout; otherwise write to file in currentDir
    private static void writeOutput(String data, String outputFile, String currentDir) {
        if (outputFile == null) {
            System.out.print(data);
        } else {
            File outFile = resolvePath(currentDir, outputFile);
            try (FileOutputStream fos = new FileOutputStream(outFile, false)) {
                fos.write(data.getBytes(StandardCharsets.UTF_8));
            } catch (IOException e) {
                // If writing fails, let the exception stay silent for this stage
            }
        }
    }

    private static File resolvePath(String currentDir, String path) {
        File f = new File(path);
        if (!f.isAbsolute()) {
            f = new File(currentDir, path);
        }
        return f;
    }

    // Full tokenizer: single quotes, double quotes, backslash rules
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