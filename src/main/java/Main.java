import java.io.File;
import java.io.IOException;
import java.util.Scanner;

public class Main {
    public static void main(String[] args) throws Exception {
        Scanner scanner = new Scanner(System.in);

        while (true) {
            System.out.print("$ ");
            String input = scanner.nextLine();

            if (input.equals("exit")) {
                break;
            } else if (input.equals("pwd")) {
                System.out.println(new File(".").getCanonicalPath());
            } else if (input.startsWith("echo ")) {
                System.out.println(input.substring(5));
            } else if (input.startsWith("type ")) {
                String name = input.substring(5);

                if (name.equals("echo") || name.equals("exit") || name.equals("type") || name.equals("pwd")) {
                    System.out.println(name + " is a shell builtin");
                    continue;
                }

                String path = System.getenv("PATH");
                boolean found = false;

                if (path != null) {
                    String[] dirs = path.split(File.pathSeparator);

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