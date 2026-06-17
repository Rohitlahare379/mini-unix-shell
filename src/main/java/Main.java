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
                String path = input.substring(3).trim();

                // Build target from currentDir + path for relative, or use as‑is if absolute
                File target = new File(path);
                if (!target.isAbsolute()) {
                    target = new File(currentDir, path);
                }

                if (target.exists() && target.isDirectory()) {
                    currentDir = target.getCanonicalPath();
                } else {
                    System.out.println("cd: " + path + ": No such file or directory");
                }

            } else if (input.startsWith("echo ")) {
                System.out.println(input.substring(5));

            } else if (input.startsWith("type ")) {
                String name = input.substring(5);

                // builtins
                if (name.equals("echo") || name.equals("exit") ||
                    name.equals("type") || name.equals("pwd") ||
                    name.equals("cd")) {
                    System.out.println(name + " is a shell builtin");
                    continue;
                }

                // search PATH for executable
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
                // external command from currentDir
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