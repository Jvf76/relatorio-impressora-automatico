# Correção de geração PDF — LAB 0.2.1

## Evidência e limite do diagnóstico

O Windows registrou APPROVED_COUNTER_FOUND seguido por LOCAL_ACTION_FAILED Exception 0x80131500 em três tentativas de 04/12/2026. A coleta chegou ao contador. No código 0.2.0, a falha da navegação para o HTML local lançava a exceção genérica PDF_RENDER_FAILED. O erro nativo de navegação não era registrado; portanto não há comprovação de seu código nativo no Windows.

A política anterior admitia apenas a origem da impressora e about:blank para navegação; recursos só admitiam a impressora. NavigateToString pode envolver URI data:. Além disso, NavigationCompleted não era correlacionado à navegação solicitada. Os testes reproduzem a incompatibilidade da política, não o comportamento de uma instância Windows.

## Alteração

Documento HTML local em diretório exclusivo da tentativa, associado a origem virtual HTTPS com SetVirtualHostNameToFolderMapping e acesso cruzado Deny. Não há servidor ou download da interface. Durante a renderização, só o endereço exato do documento é permitido. NavigationId correlaciona início e conclusão. Cada tentativa registra UUID, estágios e erro nativo sanitizado, sem HTML, credenciais ou senha SMTP.

Referência Microsoft: https://learn.microsoft.com/microsoft-edge/webview2/concepts/working-with-local-content

PDF A4 com margens explícitas, gravação parcial, validação de assinatura PDF/tamanho, publicação após sucesso e limpeza dos temporários. Erros de captura têm mensagem própria, separada de SMTP.

## Testes na VM Linux

- 14 verificações de política de atualização aprovadas.
- 23 verificações de agendamento e entrega local aprovadas (SMTP simulado).
- 30 verificações de captura, política de origem, correlação e documento aprovadas.
- 7 testes JavaScript de extração aprovados.
- Documento sintético gerado pelo ReportDocument renderizado em Chromium Linux: PDF A4 de uma página, conferido com pdfinfo. Não é evidência de impressão WebView2 em Windows.
- Compilação/publicação Windows x64 é distinta de execução no Windows.

## Preservação e validação pendente

Mesmo AppId e armazenamento DPAPI da versão anterior; nenhuma migração de configuração. LAB 0.2.0 preservado. Credenciais, endereço da impressora e configurações de e-mail não foram modificados. Nenhum e-mail foi enviado por esta validação.

No Windows, atualizar manualmente no mesmo usuário, executar Coletar PDF agora e confirmar PDF_LOCAL_DOCUMENT_READY, PDF_PRINT_STARTED e PDF_CREATED. Em falha, coletar somente as linhas da tentativa; erro nativo agora fica identificado. Geração real, atualização preservando DPAPI e SMTP ainda dependem de Windows. Instalador LAB sem Authenticode; não homologado para distribuição definitiva.
