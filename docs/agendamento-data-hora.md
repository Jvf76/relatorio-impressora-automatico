> Atualização: o formulário de data única descrito abaixo foi substituído pelo
> agendamento mensal. Consulte [agendamento mensal](agendamento-mensal.md).
> Registros antigos de coleta única permanecem únicos até serem substituídos
> explicitamente no painel. O histórico e os artefatos anteriores foram preservados.

# Coleta por data e hora — LAB 0.3.2

## Uso

- Primeiro vínculo: informar IP local da impressora e token gerado no painel. São
  dados diferentes: IP localiza o equipamento; token autoriza o cadastro da loja.
- Depois do vínculo: botão Configurar IP da impressora, sem pedir outro token.
  Identidade, credencial protegida e verificação de modelo/série são preservadas.
- Painel: Gerenciar → Agendar coleta. Data e horário (hora/minutos) em Brasília.
  Uma execução apenas; salvar novamente substitui o agendamento pendente. Cancelar
  não cancela uma coleta que já foi solicitada.
- Não há mais campos de intervalo, idade da leitura ou dia mensal no formulário.
  Campos legados permanecem no banco para preservar dados, com envio legado desativado.
- Agendar coleta não envia e-mail. O envio continua sendo uma ação separada,
  dependente do SMTP e da conferência do PDF/destinatário.

## Implementação

Migração V4 cria collection_schedule com índice parcial de horário e unicidade de
agendamento pendente por loja. API administrativa, com login e CSRF:
GET/POST/DELETE /api/stores/{id}/schedule. POST recebe localTime ISO sem offset,
interpretado explicitamente como America/Sao_Paulo, minuto inteiro, futuro e até
366 dias. Armazenamento timestamptz e auditoria sem tokens.

O servidor verifica datas vencidas a cada 10 segundos e cria tarefas no contrato
central existente. Execuções encontradas no mesmo ciclo compartilham um PDF; não
há repetição automática. SKIP LOCKED e transação impedem dupla criação concorrente.
Coletor usa polling de aproximadamente 30–35 segundos: o horário é o início da
solicitação, não uma garantia de captura no segundo zero. A coleta leva mais alguns
segundos. PC ligado, usuário logado, app na bandeja e impressora acessível são
necessários.

Após indisponibilidade do servidor superior a cinco minutos do horário marcado,
o agendamento recebe MISSED e não executa atrasado silenciosamente. Depois de uma
solicitação, mantém-se o prazo técnico de cinco minutos da coleta existente. Esse
prazo não é um intervalo de agendamento nem usa leitura antiga como substituta.
Coletor não vinculado/revogado fica UNAVAILABLE; modelo sem adaptador, UNSUPPORTED.
Veja o resultado real em Coletas: DISPATCHED significa solicitado, não coletado.

## Validação

PostgreSQL temporário: data/fuso/minuto, nenhuma execução antecipada, substituição,
cancelamento, data inválida, autenticação/CSRF, concorrência sem duplicação,
indisponibilidade e fluxo completo com credencial real de teste, claim e relatório
sintético. Navegador automatizado: remoção do campo de horas relativas e envio da
data/hora escolhidas, além dos testes existentes. C#: troca de IP preserva credencial,
rejeita IP público, localhost e URL; transporte e DPAPI simulados nos testes Linux.

Não foi instalado no Windows nem enviado e-mail neste desenvolvimento. Validar
em Windows: atualizar sem desinstalar, manter código/vínculo, configurar IP,
agendar alguns minutos à frente e conferir horário/contador no PDF.

## Entrega preparada

- Instalador LAB sem Authenticode: `/home/agenda/entregas-impressoras/UaiRelatorios-Setup-0.3.2-Lab.exe`
- Tamanho: 325373341 bytes.
- SHA-256: `CA84AAE6F00F01CA63C5B9B0E9D510D3B9AF00FD6A9483D43908055DB5A617CD`
- Pacote servidor/painel: `/home/agenda/entregas-impressoras/agendamento-0.3.2-servidor`.
- Atualizar servidor na VM: `sudo python3 /home/agenda/entregas-impressoras/agendamento-0.3.2-servidor/update.py`.
- 31 testes backend passaram, 7 do extrator JavaScript, suíte Chromium e testes
  C# (14 política de atualização, 23 entrega local, 30 captura e fluxo central
  simulado com alteração de IP preservando identidade). Build Windows sem erros.
- Não foi executado no Windows nem instalado automaticamente. Atualizar por cima
  da versão anterior, no mesmo usuário, sem remover os arquivos DPAPI.
