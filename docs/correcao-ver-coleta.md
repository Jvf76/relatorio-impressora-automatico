# Ver coleta — correção de abertura dos detalhes

Na versão publicada index-BiiayhWK.js, o botão carregava os detalhes em um article
ao final da tabela sem rolagem ou foco. Reproduzido em Chromium com 50 registros
sintéticos: título em y=4339, viewport de 720 px. Isto comprova um problema visual,
não comprova falha da API na tentativa real do usuário, à qual não houve acesso
autenticado nesta investigação.

Correção: dialog modal nativo, aberto imediatamente ao clicar, com carregamento,
erro visível, fechamento por botão/Esc e atualização periódica. Respostas de uma
seleção antiga são ignoradas ao fechar ou trocar; polling não sobrepõe requisições.

Build passou. Teste Chromium cobre clique em Ver coleta com 50 registros, loading,
modal visível, erro HTTP simulado, Esc, viewport 375px, PDF e bloqueio SMTP.
API simulada; não houve envio de e-mail real. Nenhuma mudança de backend ou Windows.
Publicação preparada em /home/agenda/entregas-impressoras/painel-ver-coleta/publicar.py,
com backup dos assets existentes e troca atômica do index. Necessita sudo nesta VM.
