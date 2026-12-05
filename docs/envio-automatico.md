# Coleta mensal com envio automático

O agendamento recebe dia, hora, minutos e destinatário obrigatório. Mantém o ajuste
de sábado/domingo para segunda-feira e a prévia das próximas seis datas. A próxima
ocorrência preserva o destinatário. Os PCs apenas coletam; SMTP fica na VM.
Remetente pretendido: relatorioimpressoras@uaitelecom.com.br, com senha informada
localmente, sem credenciais no repositório ou pacote Windows.

Fluxo: data agendada → tarefas de coleta → fim das respostas/prazo → PDF congelado
na fila → envio por SMTP. Não exige abrir navegador ou clicar para enviar. A VM
precisa estar ligada; coletor Windows e impressora precisam estar disponíveis.

No mesmo ciclo do agendador, mesmo destinatário, horário e competência formam um
único PDF. Destinatários diferentes nunca compartilham anexos. Limite operacional
atual de 500 pendências por ciclo permanece; não há homologação de capacidade em
massa. Não é prometida uma coleta consolidada única para horários diferentes.

Loja sem resposta, revogada, modelo não suportado ou erro ficam identificados no
PDF enviado. Leituras antigas não substituem ausências. Alertas de contador também
permanecem. Prazo técnico de cinco minutos não é um intervalo de agendamento.

Sem SMTP habilitado, o relatório fica READY com MAIL_DISABLED e aguarda; depois
da configuração, é enviado automaticamente. Falha PDF fica PDF_FAILED, sem um
loop de envio. Entrega incerta fica UNKNOWN/DELIVERY_UNCERTAIN, sem reenvio automático:
conferir caixa de destino antes de qualquer intervenção. SENT significa aceito pelo
SMTP, não confirmação de recebimento humano.

Migração V6 adiciona auto_recipient em collection_schedule e auto_send/mail_error
em collection_batch. Campos existentes e histórico preservados. Novos agendamentos
exigem destinatário válido; a prévia de datas não exige e-mail nem grava dados.
Os agendamentos antigos continuam sem envio até serem editados e salvos com o
endereço correto. Coletas manuais históricas não viram envios automáticos.

Gravação da fila com lock e PDF persistido; retirada de um envio com SKIP LOCKED.
Estado SENDING persistido antes do SMTP impede reenvio automático após queda em
janela de resultado incerto. Agendador mensal serializado por advisory lock para
reduzir divisão de grupos entre instâncias. Nenhuma senha ou resposta bruta SMTP
aparece na interface ou na auditoria.

## Verificação

44 testes backend passaram com PostgreSQL isolado. Incluem ciclo completo até
SMTP simulado sem ação manual, concorrência sem duplicação, SMTP inicialmente
desabilitado, relatório incompleto, falha incerta sem repetição, separação de
destinatários, agrupamento e retenção do destinatário no mês seguinte. Testes
Chromium verificam endereço obrigatório, estado automático e ausência de botão
manual nas coletas automáticas. Nenhum e-mail real foi enviado pelo desenvolvimento.

Ainda é necessário aplicar a atualização, autenticar a conta SMTP na VM e salvar
o destinatário em cada agendamento. Confirmar posteriormente recebimento real e
coleta na impressora. Não requer atualização do aplicativo Windows.

Pacote preparado: `/home/agenda/entregas-impressoras/envio-automatico-20261205`.
Aplicar: `sudo python3 /home/agenda/entregas-impressoras/envio-automatico-20261205/update.py`.
O atualizador preserva configuração SMTP e gera backup; não habilita agendas antigas
sem destinatário. Se SMTP não foi autenticado, executar configure-mail.py desse
pacote, com senha digitada no terminal da VM.
