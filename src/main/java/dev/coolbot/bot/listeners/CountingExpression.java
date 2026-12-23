package dev.coolbot.bot.listeners;

import java.util.OptionalInt;

/** Bounded integer arithmetic. Reject fractional results instead of silently rounding. */
final class CountingExpression {
    private final String text;
    private int pos;

    private CountingExpression(String text) { this.text = text; }

    static OptionalInt parse(String text) {
        if (text == null || text.length() > 160) return OptionalInt.empty();
        var parser = new CountingExpression(text);
        try {
            int value = parser.expression(0);
            return parser.peek() == -1 ? OptionalInt.of(value) : OptionalInt.empty();
        } catch (ArithmeticException | IllegalArgumentException badInput) {
            return OptionalInt.empty();
        }
    }

    private int peek() {
        while (pos < text.length() && Character.isWhitespace(text.charAt(pos))) pos++;
        return pos == text.length() ? -1 : text.charAt(pos);
    }

    private int expression(int depth) {
        int result = product(depth);
        while (peek() == '+' || peek() == '-') {
            char op = text.charAt(pos++);
            int right = product(depth);
            result = op == '+' ? Math.addExact(result, right) : Math.subtractExact(result, right);
        }
        return result;
    }

    private int product(int depth) {
        int result = atom(depth);
        while (peek() == '*' || peek() == '/') {
            char op = text.charAt(pos++);
            int right = atom(depth);
            if (op == '*') result = Math.multiplyExact(result, right);
            else {
                if (result % right != 0) throw new ArithmeticException();
                result = Math.divideExact(result, right);
            }
        }
        return result;
    }

    private int atom(int depth) {
        if (depth > 16) throw new IllegalArgumentException();
        int next = peek();
        if (next == '-' || next == '+') {
            pos++;
            int n = atom(depth + 1);
            return next == '-' ? Math.negateExact(n) : n;
        }
        if (next == '(') {
            pos++;
            int n = expression(depth + 1);
            if (peek() != ')') throw new IllegalArgumentException();
            pos++;
            return n;
        }
        int start = pos;
        while (pos < text.length() && text.charAt(pos) >= '0' && text.charAt(pos) <= '9') pos++;
        if (pos - start > 10) throw new IllegalArgumentException();
        return Integer.parseInt(text, start, pos, 10);
    }
}
