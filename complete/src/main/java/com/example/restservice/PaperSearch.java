package com.example.restservice;

import java.util.ArrayDeque;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.function.Consumer;
import java.util.regex.Pattern;

import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.web.server.ResponseStatusException;

@Service
public class PaperSearch {
  private static final int WINDOW = 220;
  private static final Pattern WORD = Pattern.compile("\\p{IsHan}+|[\\p{L}\\p{N}&&[^\\p{IsHan}]]+");
  private static final Set<String> STOP = Set.of("the", "is", "are", "in", "of", "to", "a", "an",
      "for", "and", "what", "which", "how", "was", "were", "do", "does", "did", "on", "with",
      "this", "that", "it", "from", "by", "can", "be", "as", "at", "used", "use", "什么", "如何", "哪些");
  private record Token(String term, int start, int end) {}
  public record Hit(String id, String fileName, int page, String snippet, int matches, int offset, int span) {}

  private final PaperRepository papers;

  public PaperSearch(PaperRepository papers) {
    this.papers = papers;
  }

  // Keep offsets in the original string so displayed evidence always comes from a single page.
  private static void tokenize(String text, Consumer<Token> accept) {
    var matcher = WORD.matcher(text);
    while (matcher.find()) {
      int start = matcher.start();
      if (Character.UnicodeScript.of(text.codePointAt(start)) == Character.UnicodeScript.HAN) {
        while (start < matcher.end()) {
          int next = text.offsetByCodePoints(start, 1);
          if (next == matcher.end()) break;
          int end = text.offsetByCodePoints(next, 1);
          String pair = text.substring(start, end);
          if (!STOP.contains(pair)) accept.accept(new Token(pair, start, end));
          start = next;
        }
      } else if (matcher.end() - start <= 64) {
        String word = matcher.group().toLowerCase(Locale.ROOT);
        if (!STOP.contains(word)) accept.accept(new Token(word, start, matcher.end()));
      }
    }
  }

  static Set<String> terms(String text) {
    Set<String> terms = new LinkedHashSet<>();
    tokenize(text, token -> terms.add(token.term()));
    return terms;
  }

  public List<Hit> search(String owner, String question, String paperId) {
    if (question.isBlank() || question.length() > 300) {
      throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "请输入 1 至 300 个字符的问题。");
    }
    Set<String> query = terms(question);
    if (query.isEmpty()) {
      throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "请使用英文关键词或至少两个连续汉字。");
    }
    if (paperId != null && papers.find(owner, paperId).isEmpty()) {
      throw new ResponseStatusException(HttpStatus.NOT_FOUND, "找不到这篇论文，请刷新列表。");
    }
    return papers.candidates(owner, query, paperId).stream().map(page -> bestHit(page, query))
        .sorted(Comparator.comparingInt(Hit::matches).reversed().thenComparingInt(Hit::span)
            .thenComparing(Hit::fileName).thenComparing(Hit::id).thenComparingInt(Hit::page))
        .limit(8).toList();
  }

  // Read the same page only when a comparison may have been clipped. Never join two pages.
  String extendRight(String owner, Hit hit, String quote, int limit) {
    String page = papers.pageText(owner, hit.id(), hit.page()).orElse("");
    int start = page.indexOf(quote);
    if (start < 0 || start != page.lastIndexOf(quote)) return quote;
    int end = Math.min(page.length(), start + limit);
    if (end > start && Character.isHighSurrogate(page.charAt(end - 1))) end--;
    return page.substring(start, end).strip();
  }

  // Prefer a compact cluster of distinct query terms over many repeats of a single word.
  private static Hit bestHit(PaperRepository.Source page, Set<String> query) {
    var tokens = new ArrayDeque<Token>();
    tokenize(page.content(), token -> {
      if (query.contains(token.term())) tokens.addLast(token);
    });
    var window = new ArrayDeque<Token>();
    var counts = new HashMap<String, Integer>();
    int best = 0, start = 0, span = Integer.MAX_VALUE;
    for (Token token : tokens) {
      window.addLast(token);
      counts.merge(token.term(), 1, Integer::sum);
      while (token.end() - window.getFirst().start() > WINDOW || counts.get(window.getFirst().term()) > 1) {
        counts.compute(window.removeFirst().term(), (k, n) -> n == 1 ? null : n - 1);
      }
      int width = token.end() - window.getFirst().start();
      if (counts.size() > best || counts.size() == best && width < span) {
        best = counts.size();
        span = width;
        start = window.getFirst().start();
      }
    }
    String text = page.content();
    int left = Math.max(0, Math.min(start - (WINDOW - span) / 2, text.length() - WINDOW));
    int right = Math.min(text.length(), left + WINDOW);
    if (Character.isLowSurrogate(text.charAt(left))) left--;
    if (Character.isHighSurrogate(text.charAt(right - 1))) right++;
    String snippet = (left > 0 ? "…" : "") + text.substring(left, right) + (right < text.length() ? "…" : "");
    return new Hit(page.id(), page.fileName(), page.page(), snippet, best, start - left + (left > 0 ? 1 : 0), span);
  }
}
