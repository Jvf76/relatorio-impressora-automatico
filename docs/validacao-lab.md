# Validação LAB 0.1.0 — 04/12/2026

## Artefato

- Arquivo: `UaiRelatorios-Setup-0.1.0-Lab.exe`.
- Tamanho: 324603798 bytes (309.57 MiB).
- SHA-256: `304A2E8F997EE82C393127F3A42807C1EE8BE2ABA03FC828217553A107C3D5B7`.
- Cópia na VM: `/home/agenda/entregas-impressoras/UaiRelatorios-Setup-0.1.0-Lab.exe`.
- Instalador LAB sem Authenticode; não é versão homologada.
- Inclui app WinForms, .NET 10 autocontido, WebView2 privado, licenças,
  inicialização ao login, desinstalador e manifesto de fontes do build.
- Manifesto de fontes conferido contra o código entregue.

## Testado na VM Linux

- 12 testes Java aprovados, com PostgreSQL 16 temporário: validações,
  login/logout reais com cookie e CSRF, autorização administrativa, token
  inválido/expirado/revogado/usado, ativação concorrente, recuperação idempotente,
  reinstalação sem duplicar coletor, revogação, relatório idempotente,
  credencial indevida, limitação de tentativas e tamanho de payload.
- Agendamento testado com SMTP **simulado**: envio desativado, leitura ausente
  sem bloquear outra loja, envio único e falha ambígua sem reenvio automático.
- 7 testes Node do extrator com dados sintéticos: campo correto, tabs,
  seção ausente/duplicada, identidade ausente, modelo diferente e valor inválido.
- 14 verificações .NET da política de atualização: versão, HTTPS, tamanho,
  editor, status de assinatura e integridade; não executam Authenticode Windows.
- 2 testes Playwright em Chromium Linux com respostas simuladas: login,
  inventário vazio, cadastro responsivo e exibição de leitura/offline.
- Build React/TypeScript aprovado; npm audit: zero alertas nesta execução.
- Publicação Windows x64 autocontida e compilação Inno Setup aprovadas.
- Assinatura Microsoft do executável WebView2 verificada no Linux com
  osslsigncode e CA Microsoft; hashes do CAB/executável conferidos.
- Revisão visual do painel com fixture claramente identificada como teste.

## Ainda não comprovado

Instalação/desinstalação, DPAPI, bandeja, execução ao login, PDF em uma página,
coleta no firmware real, operação offline e atualização instalada em Windows.
O comportamento real de rollback do instalador também exige teste de falhas.
Servidor não implantado; Docker Compose não executado nesta VM (Docker indisponível).
Não houve envio SMTP real, acesso à impressora, instalação em loja ou teste de carga.
Ricoh e Brother ainda sem adaptadores. Atualização bloqueada até configurar
certificado do editor e validar dois pacotes assinados no Windows.
