import org.jline.reader.LineReader;
import org.jline.reader.LineReaderBuilder;
import org.jline.terminal.Terminal;
import org.jline.terminal.TerminalBuilder;
import org.jline.reader.Completer;
import org.jline.reader.impl.completer.StringsCompleter;

public class TestJLine {
    public static void main(String[] args) throws Exception {
        Terminal terminal = TerminalBuilder.builder().system(true).build();
        Completer completer = new StringsCompleter("xyz_fox", "xyz_rat", "xyz_dog");
        LineReader reader = LineReaderBuilder.builder()
                .terminal(terminal)
                .completer(completer)
                .option(LineReader.Option.AUTO_MENU, false)
                .option(LineReader.Option.AUTO_LIST, true)
                .build();
        
        System.out.println("Type xyz_ and press TAB twice");
        reader.readLine("$ ");
    }
}
