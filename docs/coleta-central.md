# Coleta central de laboratório — 0.3.0

## Fluxo manual

1. TI cadastra a loja, modelo exato e série no painel autenticado.
2. Gera autorização de vínculo de uso único, válida por 10 minutos.
3. No Windows da loja, informa IP e autorização. Servidor já incorporado:
   https://relatorioimpressoras.uaitelecom.com.br. Sem senha SMTP no aplicativo.
4. O coletor recebe credencial individual; configuração e pendência de envio
   ficam protegidas por DPAPI CurrentUser (`central.bin`, `central-pending.bin`).
   No vínculo pendente, a autorização temporária fica protegida e é removida
   após confirmação; instalação ID/segredo persistem antes de enviar para permitir
   recuperar resposta perdida. Não copie esses arquivos entre PCs.
5. No painel, “Coletar todas as lojas agora” cria uma solicitação com prazo de
   cinco minutos. Uma solicitação por vez; até 500 lojas como limite defensivo,
   não capacidade homologada. Últimas 50 solicitações no painel.
6. App inicia ao login Windows e consulta com intervalo de cerca de 30–35 segundos.
   Falhas usam o backoff existente. Não exige porta de entrada na loja.
7. Cada tarefa concede 90 segundos antes de permitir retomada pelo mesmo coletor;
   o resultado é idempotente por UUID. Uma pendência local limitada a um PDF <=3MiB
   permite retransmitir sem coletar novamente após resposta perdida.
8. Quando termina ou expira o prazo, baixar PDF único consolidado. Pode ter mais
   de uma página conforme quantidade de lojas. Não é exportação nativa do firmware.
9. Enviar exige destinatário explícito e confirmação. Leituras faltantes/alertas
   exigem confirmação adicional. SMTP desativado bloqueia a ação.

A versão 0.3.0 pausa o agendamento SMTP local, inclusive durante o vínculo.
Configuração local 0.2.1 é preservada para recuperação; não há duplicação de
agendamento local e central. O funcionário vê estado e verificação da conexão;
loja, modelo e série vêm do cadastro autorizado. TI fornece token, não senha do painel.

## Referências fornecidas (não são coletas atuais)

| Equipamento | IP informado | Série | Campo | Validação |
|---|---|---|---|---|
| Lexmark MX511de do teste | 192.168.30.200 | 701533HH09191 | Lados monocromáticos impressos → Total | PDF local confirmado pelo usuário; fluxo central pendente |
| Outra Lexmark MX511de | 192.168.100.210 | 701533HH0917C | Contags de imp. mono | Foto de referência; não confundir com equipamento testado |
| Ricoh SP 3710SF | 192.168.3.200 | Não confirmada | Contador do total → Total de páginas | Adaptador eletrônico pendente |
| Ricoh 4510, Varjão de Minas | Não informado | G156R730202 | Counter → Total | Adaptador eletrônico pendente |
| Brother, Paracatu | Não informado | Não validada | Contagem Total de páginas | Foto do modelo parcialmente legível; confirmar modelo/série |

Nomes das lojas dos equipamentos sem localização confirmada não foram inventados.
Nenhum cadastro de produção foi criado automaticamente com dados das fotos.
Somente Lexmark MX511de fica apta a tarefas. Demais modelos constam como não
validados se cadastrados, nunca recebem contador genérico como substituto.

## API e banco

Migration V2: collection_batch e collection_task. Snapshots de nome/modelo/série
por solicitação, sem apagar V1. POST /api/batches; GET /api/batches e /{id};
GET /api/batches/{id}/pdf; POST /api/batches/{id}/send (admin + CSRF).
POST /api/collector/tasks/claim e /{id}/result exigem credencial própria.
Ativação, heartbeat e upload reutilizam contratos existentes.

Estados de tarefa: WAITING, COLLECTING, DONE, FAILED, UNAVAILABLE, UNSUPPORTED,
EXPIRED. Estados da solicitação: COLLECTING, READY, QUEUED, SENDING, SENT, UNKNOWN.
Nunca substitui uma falta de leitura por dado antigo. Contador decrescente tem
alerta. A data da coleta é a do PC, não o relógio incorreto da impressora.
SENT significa aceitação SMTP, não confirmação de entrega na caixa de entrada.
Falhas SMTP/queda após transmissão ficam UNKNOWN e não repetem automaticamente.

PDF novo gerado com Apache PDFBox 3.0.8 (Apache-2.0); não combina PDFs recebidos
nem interpreta anexos de terceiros. Fontes oficiais: https://pdfbox.apache.org/download.cgi
 e https://pdfbox.apache.org/security.html. Sem cópia de documento proprietário.

## Implantação e limitações

Pacote servidor inclui JAR, web, manifesto e update.py. Requer sudo; backup de
arquivos e pg_dump antes de aplicar, reinicia apenas uai-printers. Não altera
Uai Suporte, Nginx, senha administrativa ou configuração SMTP. Migrations são
aditivas; falha restaura binário e painel anteriores, sem apagar tabelas.

Ainda pendentes: teste real Windows/DPAPI/atualização, coleta pela nova versão,
envio real, adaptadores Ricoh/Brother, mensal consolidado e política de retenção.
O agendamento antigo por loja permanece no código legado, mas exige a propriedade
separada uai.legacy-mail-enabled (false por padrão). Habilitar o SMTP manual não
ativa esse agendamento; sua opção também foi retirada do painel. Esta entrega valida primeiro o fluxo manual.
Nenhum coletor foi instalado remotamente e nenhum e-mail real foi enviado.

## Horário com minutos

Migration V3 acrescenta send_minute (0–59, padrão 0). Cadastro/edição aceitam
minute; configurações existentes continuam no minuto zero. O painel permite
14h30, por exemplo, sempre em Brasília. Isto não habilita o envio mensal
consolidado, ainda pendente. Testes: 24 backend aprovados; formulário com minutos
validado em Chromium com API simulada. Não exige atualização do Windows.

## PDF simplificado — 05/12/2026

Para cada loja com leitura normal, o PDF passa a conter somente Loja,
Modelo/Série, Lados monocromáticos impressos — Total e Coleta (Brasília).
Removidos título geral, UUID, horário da solicitação e textos introdutórios.
Metadados/auditoria continuam no banco. Lojas sem leitura e alertas de contador
continuam identificados. PDFs já congelados para envio não são reescritos.
25 testes de backend aprovados, incluindo conteúdo do PDF simplificado e fuso.
Publicação preparada com cópia do frontend atualmente instalado, sem mudanças
no painel ou Windows, em /home/agenda/entregas-impressoras/pdf-limpo-20261205.
O usuário confirmou uma coleta central real da Lexmark em 05/12/2026 às 08:32:31
(Brasília), contador 237418. Isto não comprova envio SMTP ou outros modelos.
