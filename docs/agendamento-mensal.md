# Agendamento mensal por impressora

## Operação

Gerenciar → Agendar coleta: informar dia do mês (1–31), hora (0–23) e minutos
(0–59). Horário sempre de Brasília (America/Sao_Paulo). Não exige atualizar o
aplicativo Windows. O calendário foi removido do formulário.

A cada mês, calcula novamente o dia configurado. Sábado e domingo passam para a
segunda-feira seguinte no mesmo horário, mesmo que ela pertença ao mês seguinte.
Se o dia 29/30/31 não existir, usa o último dia do mês antes de aplicar essa regra.
Feriados não são tratados. Exemplo: dia 5 às 14:37 em dezembro/2026 → 07/12/2026
às 14:37; em janeiro/2027 → 05/01/2027 às 14:37. O ajuste não muda o dia-base 5.

O formulário consulta o backend e exibe as próximas seis datas, incluindo dia da
semana e indicação de ajuste. A prévia não grava nem executa coleta. Salvar
substitui somente a pendência; histórico permanece. Cancelar elimina a próxima
ocorrência pendente e interrompe a recorrência, sem cancelar uma tarefa já enviada.
Editar após uma execução no mês não gera outra execução para a mesma competência;
para uma coleta adicional usar a ação manual. Coletas antigas de data única não
viram recorrentes silenciosamente; o formulário informa quando serão substituídas.

PC ligado, usuário logado, app na bandeja e impressora disponível continuam
necessários. Servidor verifica vencimentos a cada 10 segundos; app consulta tarefas
aproximadamente a cada 30–35 segundos. Hora configurada inicia a solicitação, não
é uma garantia de captura instantânea. Prazo técnico de resposta continua cinco
minutos. Não se substituem ausências por contadores antigos.

O envio automático está integrado pela migração V6. Ao salvar o agendamento,
informe o destinatário. Depois da coleta ou encerramento do prazo técnico, o
servidor gera o PDF e envia sem clique manual. Agendamentos antigos sem destinatário
automático devem ser editados e salvos uma vez; registros históricos não são enviados
retroativamente. Confira [envio automático](envio-automatico.md).

## Banco e API

V5__monthly_collection.sql: dia, hora, minutos e competência na collection_schedule,
constraint de preenchimento completo e índice único por loja/competência não
cancelada. Datas armazenadas como timestamptz; competência é mês de origem, mesmo
quando a segunda-feira cai no seguinte. Sem alterações destrutivas nos registros.

POST /api/stores/{id}/schedule recebe {day,hour,minute}; GET inclui campos mensais;
DELETE cancela. POST /api/stores/{id}/schedule/preview retorna seis ocorrências.
Login administrativo e CSRF obrigatórios. Contrato antigo localTime é rejeitado.

Cada ocorrência concluída no agendador (DISPATCHED ou MISSED) insere a do próximo
mês na mesma transação. Competência + locks com SKIP LOCKED impedem execução dupla
concorrente. O lock da loja serializa alteração/cancelamento com a geração da
próxima ocorrência. Após reinício, tudo continua no PostgreSQL. Indisponibilidade
superior a cinco minutos marca MISSED; cria o próximo mês sem executar atrasado
silenciosamente. Meses antigos são tratados em ciclos limitados, sem envio em massa.

## Validação

Testes do cálculo: sábado, domingo, dia de semana, fevereiro, ano bissexto, virada
anual, segunda-feira no mês seguinte e 3.720 combinações em dez anos. Testes com
PostgreSQL isolado: execução concorrente única, progressão mensal, cancelamento,
substituição, preservação de coleta única, indisponibilidade, contrato do coletor,
autorização/CSRF e prévia sem efeitos. Chromium: campos numéricos, ausência do
calendário, prévia com ajuste e POST de dia/hora/minutos.

Validação real do agendamento com app Windows online ainda pendente. Não se
instalou nada nos computadores e nenhum e-mail foi enviado neste desenvolvimento.

## Pacote para a VM

`/home/agenda/entregas-impressoras/agendamento-mensal-20261205` contém JAR, painel,
manifesto SHA-256 e atualizador com backup. Aplicar na VM com
`sudo python3 /home/agenda/entregas-impressoras/agendamento-mensal-20261205/update.py`.
Não altera a configuração SMTP nem instala nada nos PCs.

Resultado final: 39 testes backend passaram (zero falhas), build frontend e suíte
Chromium passaram. Recorrência real com impressora continua pendente de teste.
