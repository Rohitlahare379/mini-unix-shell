import java.io.IOException;
public class TestInput {
    public static void main(String[] args) throws IOException, InterruptedException {
        // try to put terminal into raw mode
        String[] cmd = {"/bin/sh", "-c", "stty raw -echo < /dev/tty"};
        Runtime.getRuntime().exec(cmd).waitFor();

        System.out.println("Terminal in raw mode. Type some text. Press Enter (13) or Ctrl+C to quit.");
        int c;
        while ((c = System.in.read()) != -1) {
            System.out.println("Read: " + c);
            if (c == 13 || c == 3) { // Enter or Ctrl+C
                break;
            }
        }

        // restore terminal
        String[] restoreCmd = {"/bin/sh", "-c", "stty sane < /dev/tty"};
        Runtime.getRuntime().exec(restoreCmd).waitFor();
    }
}
