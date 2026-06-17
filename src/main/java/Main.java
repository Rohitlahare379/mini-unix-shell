import java.io.File;
import java.io.IOException;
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

            String cmd = tokens.get(0);

            if (cmd.equals("exit")) {
                break;

            } else if (cmd.equals("pwd")) {
                System.out.println(currentDir);

            } else if (cmd.equals("cd")) {
                String arg = tokens.size() >= 2 ? tokens.get(1) : "";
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
                    System.out.println("cd: " + arg + ": No such file or directory");
                }

            } else if (cmd.equals("echo")) {
                StringBuilder sb = new StringBuilder();
                for (int i = 1; i < tokens.size(); i++) {
                    if (i > 1) sb.append(" ");
                    sb.append(tokens.get(i));
                }
                System.out.println(sb.toString());

            } else if (cmd.equals("type")) {
                if (tokens.size() < 2) {
                    continue;
                }
                String name = tokens.get(1);

                if (name.equals("echo") || name.equals("exit") ||
                    name.equals("type") || name.equals("pwd") ||
                    name.equals("cd")) {
                    System.out.println(name + " is a shell builtin");
                    continue;
                }

                String pathEnv = System.getenv("PATH");
                boolean found = false;

                if (pathEnv != null) {
                    String[] dirs = pathEnv.split(File.pathSeparator);
                    for (String dir : dirs) {
                        File f = new File(dir, name);
                        if (f.exists() && f.canExecute()) {
                            System.out.println(name + " is " + f.getPath());
                            found = true;
                            break;
                        }
                    }
                }

                if (!found) {
                    System.out.println(name + ": not found");
                }

            } else {
                ProcessBuilder pb = new ProcessBuilder(tokens);
                pb.directory(new File(currentDir));
                pb.inheritIO();

                try {
                    Process p = pb.start();
                    p.waitFor();
                } catch (IOException e) {
                    System.out.println(input + ": command not found");
                }
            }
        }
    }

    // Quotes + backslash parsing:
    // - Single quotes: everything literal, including backslash
    // - Double quotes: everything literal for now (escaping handled in later stage)
    // - Outside quotes: backslash escapes next char and removes the '\'
    private static List<String> parseTokens(String line) {
        List<String> tokens = new ArrayList<>();
        StringBuilder current = new StringBuilder();
        boolean inSingle = false;
        boolean inDouble = false;

        for (int i = 0; i < line.length(); i++) {
            char c = line.charAt(i);

            if (inSingle) {
                if (c == '\'') {
                    inSingle = false;     // end of single-quoted segment
                } else {
                    // STAGE: Backslash within single quotes — backslash is literal here
                    current.append(c);
                }
            } else if (inDouble) {
                if (c == '\"') {
                    inDouble = false;     // end of double-quoted segment
                } else {
                    // For now, everything inside "..." is literal (next stage will refine \ handling)
                    current.append(c);
                }
            } else {
                // Outside any quotes
                if (c == '\\') {
                    // Escape next character if present
                    if (i + 1 < line.length()) {
                        char next = line.charAt(++i);
                        current.append(next);
                    }
                } else if (c == '\'') {
                    inSingle = true;
                } else if (c == '\"') {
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