import java.io.File;
import java.io.IOException;
import java.util.Scanner;

public class Main {
    public static void main(String[] args) throws Exception {
        Scanner scanner = new Scanner(System.in);
        String currentDir = System.getProperty("user.dir");

        while (true) {
            System.out.print("$ ");
            String input = scanner.nextLine();

            if (input.equals("exit")) {
                break;

            } else if (input.equals("pwd")) {
                System.out.println(currentDir);

            } else if (input.startsWith("cd ")) {
                String arg = input.substring(3).trim();
                String pathToUse;

                if (arg.equals("~")) {
                    // Home directory case
                    String home = System.getenv("HOME");
                    if (home == null || home.isEmpty()) {
                        // If HOME is not set, do nothing (tests will set it)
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

            } else if (input.startsWith("echo ")) {
                System.out.println(input.substring(5));

            } else if (input.startsWith("type ")) {
                String name = input.substring(5);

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

            } else if (!input.isEmpty()) {
                String[] parts = input.split(" ");
                ProcessBuilder pb = new ProcessBuilder(parts);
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
}