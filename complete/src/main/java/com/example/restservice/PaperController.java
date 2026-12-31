package com.example.restservice;

import java.util.List;
import java.util.Map;

import org.springframework.http.CacheControl;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;
import org.springframework.web.server.ResponseStatusException;

@RestController
@RequestMapping("/api/papers")
public class PaperController {
  private final PaperService service;
  private final PaperRepository papers;
  private final PaperSearch search;
  private final PaperQaService qa;
  private final PaperAnswerRepository history;

  public PaperController(PaperService service, PaperRepository papers, PaperSearch search,
                         PaperQaService qa, PaperAnswerRepository history) {
    this.service = service;
    this.papers = papers;
    this.search = search;
    this.qa = qa;
    this.history = history;
  }

  @PostMapping(consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
  public PaperService.ImportResult upload(@RequestParam MultipartFile file) {
    return service.upload(file);
  }

  @GetMapping
  public List<PaperRepository.Paper> list() {
    return papers.list();
  }

  @GetMapping("/search")
  public List<PaperSearch.Hit> search(@RequestParam String q, @RequestParam(required = false) String paperId) {
    return search.search(q, paperId);
  }

  @PostMapping("/evidence")
  public PaperQaService.Preview evidence(@RequestBody PaperQaService.Question input) {
    return qa.preview(input);
  }

  @PostMapping("/ask")
  public PaperQaService.Result ask(@RequestBody PaperQaService.Question input) {
    return qa.ask(input);
  }

  @GetMapping("/answers")
  public List<PaperAnswerRepository.Entry> answers(@RequestParam(required = false) String paperId) {
    return history.recent(paperId);
  }

  @DeleteMapping("/{id}")
  @ResponseStatus(HttpStatus.NO_CONTENT)
  public void delete(@PathVariable String id) {
    if (!papers.delete(id)) {
      throw new ResponseStatusException(HttpStatus.NOT_FOUND, "找不到这篇论文，请刷新列表。");
    }
  }

  @GetMapping("/{id}/pdf")
  public ResponseEntity<byte[]> pdf(@PathVariable String id) {
    return ResponseEntity.ok().contentType(MediaType.APPLICATION_PDF).cacheControl(CacheControl.noStore())
        .header("X-Content-Type-Options", "nosniff").header("Content-Disposition", "inline; filename=paper.pdf")
        .body(service.original(id));
  }

  @GetMapping("/{id}/pages/{page}/text")
  public ResponseEntity<Map<String, String>> pageText(@PathVariable String id, @PathVariable int page) {
    String text = papers.pageText(id, page).orElseThrow(() ->
        new ResponseStatusException(HttpStatus.NOT_FOUND, "找不到这张文件页，请刷新论文库。"));
    return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(Map.of("text", text));
  }

  @GetMapping("/{id}/pages/{page}")
  public ResponseEntity<byte[]> preview(@PathVariable String id, @PathVariable int page) {
    return ResponseEntity.ok().contentType(MediaType.IMAGE_PNG).cacheControl(CacheControl.noStore())
        .body(service.preview(id, page));
  }

  @ExceptionHandler({HttpMessageNotReadableException.class, MethodArgumentTypeMismatchException.class})
  public ResponseEntity<Map<String, String>> malformed() {
    return ResponseEntity.badRequest().body(Map.of("message", "请求格式错误，请检查 JSON 字段类型或页码。"));
  }

  @ExceptionHandler(ResponseStatusException.class)
  public ResponseEntity<Map<String, String>> error(ResponseStatusException e) {
    return ResponseEntity.status(e.getStatusCode()).body(Map.of("message", e.getReason()));
  }
}
