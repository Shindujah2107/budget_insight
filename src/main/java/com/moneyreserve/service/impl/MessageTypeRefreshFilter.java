package com.moneyreserve.service.impl;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

/**
 * Keeps the message type → category map current on API requests (at most one read of the list a
 * minute, see {@link MessageTypeCategorySync#refreshIfStale}). With the in-process timer this is a
 * no-op most of the time; without it (Cloud Run) it is what keeps instances in step.
 */
@Component
@RequiredArgsConstructor
public class MessageTypeRefreshFilter extends OncePerRequestFilter {

  private final MessageTypeCategorySync sync;

  @Override
  protected boolean shouldNotFilter(HttpServletRequest request) {
    return !request.getRequestURI().startsWith("/api/");
  }

  @Override
  protected void doFilterInternal(HttpServletRequest req, HttpServletResponse res, FilterChain chain)
      throws ServletException, IOException {
    sync.refreshIfStale();
    chain.doFilter(req, res);
  }
}
