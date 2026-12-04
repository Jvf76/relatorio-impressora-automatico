# Ativação concluída seguida de erro — 04/12/2026

Log Windows: CENTRAL_ACTIVATED às 20:55:13 UTC; InvalidOperationException posteriores
sem etapa/stack. Ativação foi confirmada e credencial gravada antes desse evento.
O botão de corrigir autorização era criado antes do await de ativação e permanecia
visível após sucesso. ReplacePendingToken rejeita CollectorId já preenchido com
InvalidOperationException: caminho reproduzível compatível com os erros, mas não
é prova de que todas as ocorrências reais tenham essa origem.

O backend bloqueia novo token para coletor ativo (REVOKE_EXISTING_COLLECTOR_FIRST).
Não há necessidade de revogar ou apagar central.bin para continuar esta prova.

Corrigido no código: refazer tela após ativação; impedir tela de troca de token
em vínculo ativo; mensagem específica ALREADY_ACTIVATED; erro de comunicação
central sem menção incorreta ao SMTP; logs com etapa/tipo/HRESULT, sem segredos.
Painel: coletor ativo exibe botão desabilitado Coletor já vinculado; mensagem do
servidor é traduzida e recebe foco para não ficar fora da tela.

25 testes backend aprovados, incluindo contrato JSON HTTP real de claim (deadline
é string ISO, não número). Testes .NET com armazenamento/transporte simulados
validam rejeição da troca sem alterar credencial; build C# sem avisos. Chromium
valida bloqueio do botão no painel com coletor ativo, usando API simulada.

Não foi gerado novo instalador nem alterado o Windows. Correção do painel está
preparada em /home/agenda/entregas-impressoras/painel-vinculo-ativo/publicar.py,
ainda não publicada. Próxima verificação real: sair pela bandeja e reabrir o app
para carregar o vínculo existente, então observar o estado sem inserir novo token.
Se continuar falhando, será necessária instrumentação da próxima versão LAB para
identificar a etapa real; não afirmar coleta homologada.
