package com.example.restservice;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.StringWriter;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.List;
import java.util.Locale;

import javax.imageio.ImageIO;

import org.apache.pdfbox.Loader;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.encryption.InvalidPasswordException;
import org.apache.pdfbox.rendering.PDFRenderer;
import org.apache.pdfbox.text.PDFTextStripper;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.web.multipart.MultipartFile;
import org.springframework.web.server.ResponseStatusException;

import com.example.restservice.PaperRepository.Page;
import com.example.restservice.PaperRepository.Paper;

@Service
public class PaperService {
  public record ImportResult(Paper paper, boolean duplicate) {}
  private final PaperRepository papers;

  public PaperService(PaperRepository papers) {
    this.papers = papers;
  }

  public ImportResult upload(String owner, MultipartFile file) {
    String name = file.getOriginalFilename();
    if (file.isEmpty()) throw invalid("文件为空，请选择有内容的 PDF。");
    if (file.getSize() > 12 * 1024 * 1024) {
      throw new ResponseStatusException(HttpStatus.CONTENT_TOO_LARGE, "PDF 不能超过 12 MB。");
    }
    // PowerShell and some file pickers send a generic type. Always check signature and parse below.
    String type = file.getContentType();
    boolean supported = type == null || "application/pdf".equalsIgnoreCase(type)
        || "application/octet-stream".equalsIgnoreCase(type);
    if (!supported || name == null || !name.toLowerCase(Locale.ROOT).endsWith(".pdf")) {
      throw invalid("请选择 .pdf 格式的文件。");
    }
    name = name.substring(Math.max(name.lastIndexOf('/'), name.lastIndexOf('\\')) + 1).strip();
    if (name.length() > 200 || name.chars().anyMatch(Character::isISOControl)) {
      throw invalid("请使用不超过 200 个字符的普通文件名。");
    }
    byte[] data;
    try {
      data = file.getBytes();
    } catch (IOException e) {
      throw invalid("无法读取上传的文件。");
    }
    if (data.length < 5 || !new String(data, 0, 5, StandardCharsets.US_ASCII).equals("%PDF-")) {
      throw invalid("文件头不符合 PDF 格式，请检查原文件。");
    }
    String id = digest(data);
    var existing = papers.find(owner, id);
    if (existing.isPresent()) return new ImportResult(existing.get(), true);

    List<Page> pages = extract(data);
    Paper paper = new Paper(id, name, pages.size(), System.currentTimeMillis());
    try {
      papers.save(owner, paper, data, pages);
      return new ImportResult(paper, false);
    } catch (DuplicateKeyException concurrentUpload) {
      // Only treat it as a concurrent duplicate if a complete, committed paper exists.
      return new ImportResult(papers.find(owner, id).orElseThrow(() -> concurrentUpload), true);
    }
  }

  private static String digest(byte[] data) {
    try {
      return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(data));
    } catch (NoSuchAlgorithmException e) {
      throw new IllegalStateException(e);
    }
  }

  private static List<Page> extract(byte[] data) {
    try (PDDocument doc = Loader.loadPDF(data)) {
      if (doc.isEncrypted()) throw invalid("不支持加密 PDF。");
      int count = doc.getNumberOfPages();
      if (count < 1 || count > 200) throw invalid("仅支持 1 至 200 页的 PDF。");
      var pages = new ArrayList<Page>(count);
      var pageText = new StringWriter();
      // PDFBox skips pages without content streams. Pre-fill so blank pages keep their numbers.
      for (int n = 1; n <= count; n++) pages.add(new Page(n, "", java.util.Set.of()));
      var stripper = new PDFTextStripper() {
        private int chars;
        private int postings;

        @Override
        protected void writePageEnd() {
          String text = pageText.toString().replaceAll("(?<=\\p{L})-\\R(?=\\p{Ll})", "")
              .replaceAll("[\\p{Z}\\s\\p{Cc}]+", " ").strip();
          pageText.getBuffer().setLength(0);
          chars += text.length();
          if (chars > 1_000_000) throw invalid("文本过长，请拆分论文后导入。");
          var terms = PaperSearch.terms(text);
          postings += terms.size();
          if (postings > 100_000) throw invalid("索引词条过多，请拆分论文后导入。");
          int page = getCurrentPageNo();
          pages.set(page - 1, new Page(page, text, terms));
        }
      };
      stripper.writeText(doc, pageText);
      if (pages.stream().allMatch(page -> page.terms().isEmpty())) {
        throw invalid("没有可检索文字。扫描件请先做 OCR，再上传带文字层的 PDF。");
      }
      return pages;
    } catch (InvalidPasswordException e) {
      throw invalid("不支持加密 PDF。");
    } catch (ResponseStatusException e) {
      throw e;
    } catch (IOException | RuntimeException e) {
      throw invalid("PDF 损坏或无法解析，请检查后重试。");
    }
  }

  public byte[] original(String owner, String id) {
    return papers.bytes(owner, id).orElseThrow(() ->
        new ResponseStatusException(HttpStatus.NOT_FOUND, "找不到这篇论文。"));
  }

  public byte[] preview(String owner, String id, int page) {
    try (PDDocument doc = Loader.loadPDF(original(owner, id))) {
      if (page < 1 || page > doc.getNumberOfPages()) {
        throw new ResponseStatusException(HttpStatus.NOT_FOUND, "页码超出范围。");
      }
      var box = doc.getPage(page - 1).getCropBox();
      float scale = 1600f / Math.max(box.getWidth(), box.getHeight());
      if (!Float.isFinite(scale) || scale <= 0) throw invalid("页面尺寸异常。");
      var renderer = new PDFRenderer(doc);
      renderer.setSubsamplingAllowed(true);
      var image = renderer.renderImage(page - 1, scale);
      var buffer = new ByteArrayOutputStream();
      ImageIO.write(image, "png", buffer);
      return buffer.toByteArray();
    } catch (IOException | IllegalArgumentException e) {
      throw invalid("该页无法预览，请打开 PDF 原件。");
    }
  }

  private static ResponseStatusException invalid(String message) {
    return new ResponseStatusException(HttpStatus.BAD_REQUEST, message);
  }
}
