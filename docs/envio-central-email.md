> O envio mensal automático também está implementado. Consulte
> [envio automático](envio-automatico.md). O fluxo manual abaixo permanece disponível.

# Envio central por e-mail

O envio manual está implementado em POST /api/batches/{id}/send: congela um PDF,
coloca na fila e envia um único anexo. O estado SENT indica aceite SMTP, não
confirmação de leitura/recebimento. Falha ambígua fica UNKNOWN sem reenvio automático.

GET /api/mail/status exige administrador e retorna somente enabled. Não retorna
senha, usuário ou outros segredos. A interface desabilita o envio se a configuração
não estiver habilitada e mostra orientação. Habilitado não é prova de autenticação
ou entrega; falhas posteriores ainda podem ocorrer.

Configurar com deployment/vm/configure-mail.py em terminal local sudo: informar
usuário e senha SMTP, confirmar HABILITAR. Senha digitada sem exibição, nunca em
argumento de comando. Script testa STARTTLS com validação normal e login sem enviar
mensagem, antes de alterar server.env root0600. Preserva backup, grava atomicamente,
reinicia somente uai-printers e restaura configuração se a API não subir. Mantém
agendamento legado de envio desativado. Nenhuma senha vai ao app Windows ou Git.

Validado na VM nesta revisão: conexão mx1.uaitelecom.com.br:587, certificado TLS,
32 testes de backend (SMTP simulado, anexo único, não duplicação, acesso administrativo),
Chromium (24px entre botão e tabela, envio bloqueado quando desabilitado, erros).
Ainda depende de senha informada localmente: login SMTP e envio real pelo painel,
seguido de confirmação do destinatário. Não foi enviado e-mail no desenvolvimento.
