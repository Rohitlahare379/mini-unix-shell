package shell.parser;

import shell.models.Pipeline;
import shell.models.Redirection;
import shell.models.SimpleCommand;
import shell.models.Token;

import java.util.List;

public class Parser {
    private final List<Token> tokens;
    private int pos = 0;

    public Parser(List<Token> tokens) {
        this.tokens = tokens;
    }

    public Pipeline parse() {
        Pipeline pipeline = new Pipeline();
        SimpleCommand currentCommand = null;

        while (pos < tokens.size()) {
            Token token = tokens.get(pos);

            if (token.getType() == Token.Type.EOF) {
                break;
            }

            if (token.getType() == Token.Type.WORD) {
                if (currentCommand == null) {
                    currentCommand = new SimpleCommand(token.getValue());
                    pipeline.addCommand(currentCommand);
                } else {
                    currentCommand.addArgument(token.getValue());
                }
                pos++;
            } else if (isRedirection(token.getType())) {
                if (currentCommand == null) {
                    currentCommand = new SimpleCommand(""); // Dummy command
                    pipeline.addCommand(currentCommand);
                }
                pos++;
                if (pos < tokens.size() && tokens.get(pos).getType() == Token.Type.WORD) {
                    String target = tokens.get(pos).getValue();
                    currentCommand.addRedirection(createRedirection(token.getType(), target));
                    pos++;
                } else {
                    System.err.println("Syntax error: missing target for redirection");
                    break;
                }
            } else if (token.getType() == Token.Type.PIPE) {
                if (currentCommand == null || currentCommand.getCommandName().isEmpty()) {
                    System.err.println("Syntax error near unexpected token `|'");
                    return new Pipeline();
                }
                currentCommand = null; // Next word starts a new command
                pos++;
            } else if (token.getType() == Token.Type.BACKGROUND) {
                pipeline.setRunInBackground(true);
                pos++;
                break; // Ignore anything after &
            } else {
                pos++;
            }
        }

        if (currentCommand == null && pos > 0 && tokens.get(pos-1).getType() == Token.Type.PIPE) {
            System.err.println("Syntax error near unexpected token `|'");
            return new Pipeline();
        }

        return pipeline;
    }

    private boolean isRedirection(Token.Type type) {
        return type == Token.Type.REDIRECT_OUT ||
               type == Token.Type.REDIRECT_APPEND ||
               type == Token.Type.REDIRECT_OUT_1 ||
               type == Token.Type.REDIRECT_APPEND_1 ||
               type == Token.Type.REDIRECT_ERR_2 ||
               type == Token.Type.REDIRECT_APPEND_2;
    }

    private Redirection createRedirection(Token.Type tokenType, String target) {
        Redirection.Type type = null;
        switch (tokenType) {
            case REDIRECT_OUT:
            case REDIRECT_OUT_1:
                type = Redirection.Type.STDOUT;
                break;
            case REDIRECT_APPEND:
            case REDIRECT_APPEND_1:
                type = Redirection.Type.STDOUT_APPEND;
                break;
            case REDIRECT_ERR_2:
                type = Redirection.Type.STDERR;
                break;
            case REDIRECT_APPEND_2:
                type = Redirection.Type.STDERR_APPEND;
                break;
            default:
                throw new IllegalArgumentException("Unknown redirection token: " + tokenType);
        }
        return new Redirection(type, target);
    }
}
