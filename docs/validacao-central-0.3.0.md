# Validação central 0.3.0 — 04/12/2026

- Backend: 22 testes aprovados, sem falhas ou testes ignorados, PostgreSQL temporário.
- .NET: 14 verificações de atualização, 23 de agendamento legado e 30 de captura/renderização aprovadas; testes centrais adicionais de ativação, upload autenticado, perda de resposta e persistência offline aprovados com armazenamento/transporte simulados.
- JavaScript: 7 testes do extrator aprovados.
- Navegador Chromium Linux: solicitação, tabela por loja, link PDF, ausência do menu de atualização e erro SMTP desativado aprovados com API simulada.
- PDFBox leu o PDF gerado em teste, conferindo uma página e contador/loja sintéticos.
- SMTP simulado: um anexo e uma transmissão; falha incerta sem repetição automática.
- Compilação Windows x64 e Inno concluídas; manifesto dos fontes conferido. Não houve execução Windows desta versão.

## Artefatos

Servidor: `/home/agenda/entregas-impressoras/central-0.3.0-servidor` (update.py, configure-mail.py, JAR, web e manifesto).
Windows: `/home/agenda/entregas-impressoras/UaiRelatorios-Setup-0.3.0-Lab.exe`
Tamanho: 325371217 bytes.
SHA-256: `0E9F37A8EB4DE113459C8B0DE56629AC53DF4F8DDD89ECF3638F9E538C230277`.
LAB sem Authenticode, com .NET e WebView2 privados. Não é pacote homologado.

## Pendente

Aplicar update.py com sudo na VM e confirmar login; vincular Windows com autorização do painel; solicitar coleta da Lexmark real; conferir PDF consolidado; configurar SMTP localmente e enviar manualmente após conferência. Não houve publicação no servidor neste turno, instalação Windows ou envio de e-mail real. DPAPI, atualização e inicialização automática precisam de validação Windows desta versão. Ricoh/Brother e mensal consolidado continuam pendentes.
