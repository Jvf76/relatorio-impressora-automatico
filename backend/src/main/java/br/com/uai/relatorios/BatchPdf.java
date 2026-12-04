package br.com.uai.relatorios;

import java.io.*;
import java.time.*;
import java.time.format.DateTimeFormatter;
import java.util.*;
import org.apache.pdfbox.pdmodel.*;
import org.apache.pdfbox.pdmodel.common.PDRectangle;
import org.apache.pdfbox.pdmodel.font.*;

final class BatchPdf {
  static String safe(Object value) {
    String s = Objects.toString(value, "—");
    return s.replaceAll("[\\p{Cntrl}]", " ").replaceAll("[^\\x20-\\x7E\\u00A0-\\u00FF]", "-");
  }

  static String date(Object v) {
    if (v == null) return "Sem leitura";
    Instant i = v instanceof java.sql.Timestamp t ? t.toInstant() : (Instant) v;
    return DateTimeFormatter.ofPattern("dd/MM/yyyy HH:mm:ss XXX")
        .withZone(ZoneId.of("America/Sao_Paulo"))
        .format(i);
  }

  static byte[] create(UUID id, Object created, List<Map<String, Object>> rows) throws IOException {
    try (var doc = new PDDocument();
        var out = new ByteArrayOutputStream()) {
      var font = new PDType1Font(Standard14Fonts.FontName.HELVETICA);
      List<String> lines = new ArrayList<>();
      lines.add("Uai Telecom - Relatorio consolidado de impressoras");
      lines.add("Solicitacao: " + id);
      lines.add("Solicitado em: " + date(created));
      lines.add("Contadores acumulados. Nao representam o consumo mensal.");
      lines.add("Documento gerado pelo sistema; nao e o relatorio nativo do fabricante.");
      lines.add("");
      for (var r : rows) {
        lines.add("Loja: " + safe(r.get("store_name")));
        lines.add("Modelo: " + safe(r.get("model")) + " | Serie: " + safe(r.get("serial")));
        if ("DONE".equals(r.get("status"))) {
          lines.add("Lados monocromaticos impressos - Total: " + r.get("counter"));
          lines.add("Coleta: " + date(r.get("collected_at")));
          if (r.get("warning") != null)
            lines.add("ATENCAO: contador diminuiu; conferir antes de utilizar.");
        } else
          lines.add(
              "SEM LEITURA NESTA SOLICITACAO: "
                  + safe(r.get("status"))
                  + " / "
                  + safe(r.get("error_code")));
        lines.add("");
      }
      List<String> wrapped = new ArrayList<>();
      for (String line : lines) {
        line = safe(line);
        while (line.length() > 88) {
          wrapped.add(line.substring(0, 88));
          line = line.substring(88);
        }
        wrapped.add(line);
      }
      for (int start = 0; start < wrapped.size(); start += 48) {
        var page = new PDPage(PDRectangle.A4);
        doc.addPage(page);
        try (var c = new PDPageContentStream(doc, page)) {
          c.beginText();
          c.setFont(font, 10);
          c.setLeading(15);
          c.newLineAtOffset(36, 800);
          for (String line : wrapped.subList(start, Math.min(start + 48, wrapped.size()))) {
            c.showText(line);
            c.newLine();
          }
          c.endText();
        }
      }
      doc.save(out);
      return out.toByteArray();
    }
  }
}
