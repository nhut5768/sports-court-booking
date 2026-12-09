package vn.uth.court;

import jakarta.servlet.http.HttpServletRequest;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.web.bind.annotation.ControllerAdvice;
import org.springframework.web.bind.annotation.ModelAttribute;

/**
 * Absolute addresses for the page head (fragments :: head): canonical link and link previews
 * (Open Graph) must use the public site address, not whatever host the request came through.
 */
@ControllerAdvice
public class PageSeoAdvice {
 static final String DEFAULT_PUBLIC_URL = "https://sannha.site";

 private final String publicUrl;

 PageSeoAdvice(@Value("${sannha.public-url:" + DEFAULT_PUBLIC_URL + "}") String publicUrl) {
  this.publicUrl = normalize(publicUrl);
 }

 static String normalize(String url) {
  String value = url == null || url.isBlank() ? DEFAULT_PUBLIC_URL : url.strip();
  return value.endsWith("/") ? value.substring(0, value.length() - 1) : value;
 }

 @ModelAttribute("publicUrl")
 String publicUrl() {
  return publicUrl;
 }

 /** The page without its query string: filtered or dated variants of a page share one canonical address. */
 @ModelAttribute("canonicalUrl")
 String canonicalUrl(HttpServletRequest request) {
  return publicUrl + request.getRequestURI().substring(request.getContextPath().length());
 }
}
