package br.com.uai.relatorios;

import jakarta.servlet.*;
import jakarta.servlet.http.*;
import java.io.*;
import java.time.*;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.*;
import org.springframework.http.HttpMethod;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.core.userdetails.*;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.web.*;
import org.springframework.security.web.authentication.UsernamePasswordAuthenticationFilter;
import org.springframework.web.filter.OncePerRequestFilter;

@Configuration
public class SecurityConfig {
  @Bean
  PasswordEncoder passwords() {
    return new BCryptPasswordEncoder(12);
  }

  @Bean
  UserDetailsService users(
      @Value("${uai.admin}") String login, @Value("${uai.password-hash}") String hash) {
    Policy.check(hash.startsWith("$2") && hash.length() == 60, "ADMIN_PASSWORD_HASH_REQUIRED");
    return new org.springframework.security.provisioning.InMemoryUserDetailsManager(
        User.withUsername(login).password(hash).roles("ADMIN").build());
  }

  @Bean
  SecurityFilterChain security(HttpSecurity h, JdbcTemplate db) throws Exception {
    h.authorizeHttpRequests(
            a ->
                a.requestMatchers(HttpMethod.GET, "/api/csrf", "/api/collector/release")
                    .permitAll()
                    .requestMatchers(
                        HttpMethod.POST,
                        "/api/login",
                        "/api/collector/activate",
                        "/api/collector/heartbeat",
                        "/api/collector/unregister",
                        "/api/collector/reports",
                        "/api/collector/tasks/claim",
                        "/api/collector/tasks/*/result")
                    .permitAll()
                    .anyRequest()
                    .hasRole("ADMIN"))
        .csrf(c -> c.ignoringRequestMatchers("/api/collector/**"))
        .formLogin(
            f ->
                f.loginProcessingUrl("/api/login")
                    .successHandler(
                        (q, r, a) -> {
                          db.update(
                              "INSERT INTO audit(action,subject) VALUES('ADMIN_LOGIN',?)",
                              a.getName());
                          r.setStatus(204);
                        })
                    .failureHandler((q, r, e) -> r.setStatus(401)))
        .logout(
            l ->
                l.logoutUrl("/api/logout")
                    .deleteCookies("JSESSIONID")
                    .logoutSuccessHandler((q, r, a) -> r.setStatus(204)))
        .exceptionHandling(e -> e.authenticationEntryPoint((q, r, x) -> r.sendError(401)))
        .addFilterBefore(
            new OncePerRequestFilter() {
              protected void doFilterInternal(
                  HttpServletRequest q, HttpServletResponse r, FilterChain chain)
                  throws ServletException, IOException {
                if (q.getContentLengthLong() > 4500000) {
                  r.sendError(413);
                  return;
                }
                if (q.getRequestURI().equals("/api/login")
                    || q.getRequestURI().equals("/api/collector/activate")) {
                  String key = q.getRequestURI() + ":" + q.getRemoteAddr();
                  Integer n =
                      db.queryForObject(
                          "INSERT INTO rate_limit(key,window_at,count) VALUES (?,now(),1) ON"
                              + " CONFLICT(key) DO UPDATE SET count=CASE WHEN rate_limit.window_at"
                              + " < now()-interval '15 minutes' THEN 1 ELSE rate_limit.count+1"
                              + " END,window_at=CASE WHEN rate_limit.window_at < now()-interval '15"
                              + " minutes' THEN now() ELSE rate_limit.window_at END RETURNING"
                              + " count",
                          Integer.class,
                          key);
                  if (n > 20) {
                    r.sendError(429);
                    return;
                  }
                }
                if (q.getRequestURI().startsWith("/api/collector/")
                    && q.getMethod().equals("POST")) {
                  byte[] body = q.getInputStream().readNBytes(4500001);
                  if (body.length > 4500000) {
                    r.sendError(413);
                    return;
                  }
                  q = new BoundedBody(q, body);
                }
                chain.doFilter(q, r);
              }
            },
            UsernamePasswordAuthenticationFilter.class);
    return h.build();
  }
}
