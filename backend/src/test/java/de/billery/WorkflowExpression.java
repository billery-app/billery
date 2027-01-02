package de.billery;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * A small evaluator for the GitHub Actions expression language, enough to check what a workflow
 * condition or {@code env:} value really evaluates to for a given event, instead of only looking
 * for words in it (a condition with {@code !=} in place of {@code ==} must fail a test).
 *
 * <p>Supported: literals ({@code 'text'} with {@code ''} as quote, numbers, {@code true}, {@code
 * false}, {@code null}), property access ({@code a.b}, {@code a['b']}, {@code a[0]}), {@code !},
 * {@code == != < <= > >=}, {@code && ||} (returning an operand, as GitHub does), parentheses and
 * the functions {@code format}, {@code contains}, {@code startsWith}, {@code endsWith}, {@code
 * success}, {@code always}, {@code failure} and {@code cancelled}. Strings compare ignoring case,
 * operands of different types compare as numbers, a missing property is {@code null}. Anything else
 * throws {@link IllegalArgumentException}.
 */
final class WorkflowExpression {

  private static final Pattern TEMPLATE = Pattern.compile("\\$\\{\\{(.*?)}}", Pattern.DOTALL);
  private static final Pattern TOKEN =
      Pattern.compile(
          "\\s*(?:(?<str>'(?:[^']|'')*')|(?<num>\\d+(?:\\.\\d+)?)|(?<id>[A-Za-z_][\\w-]*)"
              + "|(?<op>==|!=|<=|>=|&&|\\|\\||[<>!.()\\[\\],]))");

  private final List<String> tokens = new ArrayList<>();
  private final Map<String, Object> context;
  private int pos;

  private WorkflowExpression(String source, Map<String, Object> context) {
    this.context = context;
    Matcher m = TOKEN.matcher(source);
    int at = 0;
    while (at < source.length() && !source.substring(at).isBlank()) {
      if (!m.find(at) || m.start() != at) {
        throw new IllegalArgumentException("unsupported expression: " + source);
      }
      tokens.add(m.group().strip());
      at = m.end();
    }
  }

  /** Evaluates a condition ({@code if:}), with or without the {@code ${{ }}} wrapper. */
  static boolean condition(String source, Map<String, Object> context) {
    String trimmed = source.strip();
    Matcher whole = TEMPLATE.matcher(trimmed);
    String expr = whole.matches() ? whole.group(1) : trimmed;
    return truthy(evaluate(expr, context));
  }

  /** Evaluates a value with embedded {@code ${{ }}} templates, as the runner does for env:. */
  static String interpolate(String source, Map<String, Object> context) {
    Matcher m = TEMPLATE.matcher(source);
    StringBuilder out = new StringBuilder();
    while (m.find()) {
      m.appendReplacement(out, Matcher.quoteReplacement(text(evaluate(m.group(1), context))));
    }
    m.appendTail(out);
    return out.toString();
  }

  static Object evaluate(String expr, Map<String, Object> context) {
    WorkflowExpression e = new WorkflowExpression(expr, context);
    Object value = e.or();
    if (e.pos != e.tokens.size()) {
      throw new IllegalArgumentException("unexpected " + e.tokens.get(e.pos) + " in " + expr);
    }
    return value;
  }

  private String peek() {
    return pos < tokens.size() ? tokens.get(pos) : "";
  }

  private void expect(String token) {
    if (!token.equals(peek())) {
      throw new IllegalArgumentException("expected " + token + " at " + peek());
    }
    pos++;
  }

  private Object or() {
    Object left = and();
    while ("||".equals(peek())) {
      pos++;
      Object right = and();
      left = truthy(left) ? left : right;
    }
    return left;
  }

  private Object and() {
    Object left = comparison();
    while ("&&".equals(peek())) {
      pos++;
      Object right = comparison();
      left = truthy(left) ? right : left;
    }
    return left;
  }

  private Object comparison() {
    Object left = unary();
    String op = peek();
    if (List.of("==", "!=", "<", "<=", ">", ">=").contains(op)) {
      pos++;
      Object right = unary();
      return switch (op) {
        case "==" -> same(left, right);
        case "!=" -> !same(left, right);
        default -> compareNumbers(op, number(left), number(right));
      };
    }
    return left;
  }

  private static boolean compareNumbers(String op, double left, double right) {
    return switch (op) {
      case "<" -> left < right;
      case "<=" -> left <= right;
      case ">" -> left > right;
      default -> left >= right;
    };
  }

  private Object unary() {
    if ("!".equals(peek())) {
      pos++;
      return !truthy(unary());
    }
    return postfix();
  }

  private Object postfix() {
    Object value = primary();
    while (true) {
      if (".".equals(peek())) {
        pos++;
        value = member(value, tokens.get(pos++));
      } else if ("[".equals(peek())) {
        pos++;
        Object key = or();
        expect("]");
        value = key instanceof Number n ? index(value, n.intValue()) : member(value, text(key));
      } else {
        return value;
      }
    }
  }

  private Object primary() {
    String t = tokens.get(pos++);
    if ("(".equals(t)) {
      Object value = or();
      expect(")");
      return value;
    }
    if (t.startsWith("'")) {
      return t.substring(1, t.length() - 1).replace("''", "'");
    }
    if (Character.isDigit(t.charAt(0))) {
      return new BigDecimal(t);
    }
    switch (t) {
      case "true":
        return true;
      case "false":
        return false;
      case "null":
        return null;
      default:
        break;
    }
    if ("(".equals(peek())) {
      pos++;
      List<Object> args = new ArrayList<>();
      while (!")".equals(peek())) {
        args.add(or());
        if (",".equals(peek())) {
          pos++;
        }
      }
      expect(")");
      return call(t, args);
    }
    return context.get(t);
  }

  private static Object call(String name, List<Object> args) {
    switch (name.toLowerCase(Locale.ROOT)) {
      case "success", "always":
        return true;
      case "failure", "cancelled":
        return false;
      case "contains":
        if (args.get(0) instanceof List<?> list) {
          return list.stream().anyMatch(item -> same(item, args.get(1)));
        }
        return lower(args.get(0)).contains(lower(args.get(1)));
      case "startswith":
        return lower(args.get(0)).startsWith(lower(args.get(1)));
      case "endswith":
        return lower(args.get(0)).endsWith(lower(args.get(1)));
      case "format":
        String out = text(args.get(0));
        for (int i = 1; i < args.size(); i++) {
          out = out.replace("{" + (i - 1) + "}", text(args.get(i)));
        }
        return out;
      default:
        throw new IllegalArgumentException("unsupported function " + name);
    }
  }

  private static Object member(Object value, String key) {
    return value instanceof Map<?, ?> map ? map.get(key) : null;
  }

  private static Object index(Object value, int i) {
    return value instanceof List<?> list && i >= 0 && i < list.size() ? list.get(i) : null;
  }

  private static boolean same(Object left, Object right) {
    if (left == null || right == null) {
      return left == right;
    }
    if (left instanceof String a && right instanceof String b) {
      return a.equalsIgnoreCase(b);
    }
    if (left instanceof Map
        || left instanceof List
        || right instanceof Map
        || right instanceof List) {
      return left == right;
    }
    return number(left) == number(right);
  }

  private static double number(Object value) {
    if (value == null) {
      return 0;
    }
    if (value instanceof Boolean b) {
      return b ? 1 : 0;
    }
    if (value instanceof Number n) {
      return n.doubleValue();
    }
    String s = text(value).strip();
    if (s.isEmpty()) {
      return 0;
    }
    try {
      return Double.parseDouble(s);
    } catch (NumberFormatException e) {
      return Double.NaN;
    }
  }

  static boolean truthy(Object value) {
    if (value == null) {
      return false;
    }
    if (value instanceof Boolean b) {
      return b;
    }
    if (value instanceof Number n) {
      return n.doubleValue() != 0;
    }
    return !(value instanceof String s) || !s.isEmpty();
  }

  private static String lower(Object value) {
    return text(value).toLowerCase(Locale.ROOT);
  }

  /** The string form the runner uses: empty for null, integers without a fraction. */
  static String text(Object value) {
    if (value == null) {
      return "";
    }
    if (value instanceof BigDecimal d) {
      return d.stripTrailingZeros().toPlainString();
    }
    return String.valueOf(value);
  }
}
