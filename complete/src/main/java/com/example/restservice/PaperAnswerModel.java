package com.example.restservice;

@FunctionalInterface
public interface PaperAnswerModel {
  String generate(String instructions, String evidence);
}
