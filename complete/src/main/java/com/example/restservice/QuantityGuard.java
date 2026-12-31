package com.example.restservice;

import java.util.HashMap;
import java.util.HashSet;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

// A conservative check for explicit measurements, not a unit converter or a semantic judge.
final class QuantityGuard {
  private static final Map<String, String> UNITS = new HashMap<>();
  private static final Pattern ASKED;
  private static final Pattern VALUE;
  private record Quantity(String value, String unit) {}

  static {
    aliases("kg 千克 公斤 kilogram kilograms", "g 克 gram grams", "km 千米 公里",
        "cm 厘米", "mm 毫米", "m 米 meter meters", "l 升 liter liters litre litres", "ml 毫升",
        "°c ℃ 摄氏度", "ms 毫秒 milliseconds", "s 秒 second seconds", "h 小时 hour hours",
        "hz 赫兹", "khz 千赫", "mhz 兆赫", "ghz 吉赫", "w 瓦 瓦特 watts", "kw 千瓦",
        "kwh 千瓦时", "db 分贝", "dbm", "v 伏 伏特 volts", "gb", "mb", "kb",
        "% ％ percent", "usd 美元 dollar dollars $", "cny 人民币 元 ￥", "eur 欧元 €");
    String unit = UNITS.keySet().stream().sorted((a, b) -> Integer.compare(b.length(), a.length()))
        .map(Pattern::quote).collect(Collectors.joining("|", "(?:", ")(?![a-z])"));
    ASKED = Pattern.compile("(?:多少|几|单位为|单位是)\\s*(" + unit + ")");
    VALUE = Pattern.compile("([$￥€])?\\s*((?<!\\d)[−-]?(?:\\d{1,3}(?:,\\d{3})+|\\d+)(?:\\.\\d+)?)"
        + "(?:\\s*(" + unit + "))?");
  }

  private QuantityGuard() {}

  private static void aliases(String... groups) {
    for (String group : groups) {
      String[] words = group.split(" ");
      for (String word : words) UNITS.put(word, words[0]);
    }
  }

  private static Set<Quantity> quantities(String text) {
    var values = new HashSet<Quantity>();
    var m = VALUE.matcher(text.toLowerCase(Locale.ROOT));
    while (m.find()) {
      String unit = m.group(1) == null ? m.group(3) : m.group(1);
      values.add(new Quantity(m.group(2).replace(",", "").replace('−', '-'), UNITS.getOrDefault(unit, "")));
    }
    return values;
  }

  static boolean supportsQuestion(String question, String text) {
    var asked = ASKED.matcher(question.toLowerCase(Locale.ROOT));
    if (!asked.find()) return true;
    var available = quantities(text);
    do {
      String unit = UNITS.get(asked.group(1));
      if (available.stream().noneMatch(q -> q.unit().equals(unit))) return false;
    } while (asked.find());
    return true;
  }

  static boolean supportsAnswer(String answer, String text) {
    var available = quantities(text);
    return quantities(answer).stream().allMatch(claim -> available.stream().anyMatch(q ->
        q.value().equals(claim.value()) && (claim.unit().isEmpty() || q.unit().equals(claim.unit()))));
  }
}
