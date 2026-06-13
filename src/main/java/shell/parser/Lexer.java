package shell.parser;

import shell.models.Token;

import java.util.ArrayList;
import java.util.List;

public class Lexer {
    private final String input;
    private int pos = 0;

    public Lexer(String input) {
        this.input = input;
    }

    public List<Token> tokenize() {
        List<Token> tokens = new ArrayList<>();
        while (pos < input.length()) {
            char c = input.charAt(pos);
            if (Character.isWhitespace(c)) {
                pos++;
                continue;
            }

            // Check for operators before reading a word
            if (match(">>")) { tokens.add(new Token(Token.Type.REDIRECT_APPEND, ">>")); continue; }
            if (match("1>>")) { tokens.add(new Token(Token.Type.REDIRECT_APPEND_1, "1>>")); continue; }
            if (match("2>>")) { tokens.add(new Token(Token.Type.REDIRECT_APPEND_2, "2>>")); continue; }
            if (match(">")) { tokens.add(new Token(Token.Type.REDIRECT_OUT, ">")); continue; }
            if (match("1>")) { tokens.add(new Token(Token.Type.REDIRECT_OUT_1, "1>")); continue; }
            if (match("2>")) { tokens.add(new Token(Token.Type.REDIRECT_ERR_2, "2>")); continue; }
            if (match("|")) { tokens.add(new Token(Token.Type.PIPE, "|")); continue; }
            if (match("&")) { tokens.add(new Token(Token.Type.BACKGROUND, "&")); continue; }

            String word = readWord();
            if (!word.isEmpty()) {
                tokens.add(new Token(Token.Type.WORD, word));
            }
        }
        tokens.add(new Token(Token.Type.EOF, ""));
        return tokens;
    }

    private boolean match(String str) {
        if (pos + str.length() <= input.length() && input.substring(pos, pos + str.length()).equals(str)) {
            pos += str.length();
            return true;
        }
        return false;
    }

    private String readWord() {
        StringBuilder sb = new StringBuilder();
        boolean inSingleQuotes = false;
        boolean inDoubleQuotes = false;

        while (pos < input.length()) {
            char c = input.charAt(pos);

            if (inSingleQuotes) {
                if (c == '\'') {
                    inSingleQuotes = false;
                    pos++;
                } else {
                    sb.append(c);
                    pos++;
                }
            } else if (inDoubleQuotes) {
                if (c == '"') {
                    inDoubleQuotes = false;
                    pos++;
                } else if (c == '\\') {
                    if (pos + 1 < input.length()) {
                        char next = input.charAt(pos + 1);
                        if (next == '\\' || next == '$' || next == '"' || next == '\n') {
                            sb.append(next);
                            pos += 2;
                        } else {
                            sb.append(c);
                            pos++;
                        }
                    } else {
                        sb.append(c);
                        pos++;
                    }
                } else {
                    sb.append(c);
                    pos++;
                }
            } else {
                // Not inside any quotes
                if (c == '\'') {
                    inSingleQuotes = true;
                    pos++;
                } else if (c == '"') {
                    inDoubleQuotes = true;
                    pos++;
                } else if (c == '\\') {
                    if (pos + 1 < input.length()) {
                        sb.append(input.charAt(pos + 1));
                        pos += 2;
                    } else {
                        sb.append(c);
                        pos++;
                    }
                } else if (Character.isWhitespace(c)) {
                    break;
                } else if (c == '>' || c == '|' || c == '&') {
                    // Unquoted operator ends the word
                    break;
                } else {
                    sb.append(c);
                    pos++;
                }
            }
        }
        return sb.toString();
    }
}
