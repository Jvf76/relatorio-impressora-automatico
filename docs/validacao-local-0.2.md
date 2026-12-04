# LAB local 0.2.0 — 04/12/2026

- Arquivo: `/home/agenda/entregas-impressoras/UaiRelatorios-Setup-0.2.0-Lab.exe`.
- Tamanho: 325361294 bytes (310.29 MiB).
- SHA-256: `3EC9283C4508611A337C1E7D6B5A03A39211AA85BA16257B7A596C4B095A687A`.
- Pacote LAB sem assinatura Authenticode própria; 0.1.0 preservado.
- Inclui aplicativo, .NET, WebView2 privado, MailKit/MimeKit e licenças.
- Manifesto das fontes do pacote conferido contra o código atual.

## Validação na VM Linux

- 23 verificações do agendamento/entrega local: envio desativado, dia/horário,
  meses curtos, atraso, agrupamento de meses perdidos, envio único por cursor,
  backoff, atualização de leitura antiga, regressão de contador, falha antes
  e depois da transmissão, reinício durante envio, confirmação/reenvio manual
  e erro ao persistir estado antes de enviar.
- SMTP simulado por interface, sem conexões de e-mail reais.
- 14 verificações dos utilitários de política de atualização; não validam
  Authenticode no Windows nem execução do instalador.
- 7 testes do extrator Lexmark com dados sintéticos.
- Build e publicação win-x64 e compilação Inno Setup concluídos.
- Auditoria NuGet do aplicativo, incluindo transitivas: nenhum alerta reportado.
- Não há chamadas à API central no aplicativo; cadastro/heartbeat/upload removidos.

## Pendente no Windows

Instalação e atualização sobre 0.1, DPAPI, bandeja, execução ao login,
consulta à impressora real, paginação do PDF, SMTP/TLS real, recebimento do e-mail,
recuperação após queda do PC e desinstalação. Atualização por arquivo exige editor
configurado e pacote assinado. O LAB bloqueia essa função até haver esse editor.
Não é homologação. Nenhum computador de loja foi instalado ou alterado.
