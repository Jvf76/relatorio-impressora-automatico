# Teste do modo local 0.2 — uma etapa por vez

1. Copie o instalador 0.2 e confira o SHA-256. Preserve o pacote 0.1.
2. Execute o assistente no Windows autorizado, sem instalar em outras lojas.
3. Abra o aplicativo: não deve pedir servidor HTTPS nem token.
4. Configure loja, IP e série da Lexmark. Deixe envio de e-mail desativado.
5. Use Coletar PDF agora e confira o contador com a mesma seção da impressora.
6. Confira que o PDF possui identificação, hora real e cabe em uma página.
7. Feche a janela e confira bandeja. Reinicie, entre no mesmo usuário e confira retorno.
8. Só depois configure SMTP e habilite envio ao destinatário de teste autorizado.
9. Verifique aceitação pelo SMTP e recebimento do PDF; nova verificação não deve duplicar.
10. Teste indisponibilidade, atraso após PC desligado e entrega incerta, sem usar clientes reais.
11. Atualização, preservação da configuração e desinstalação exigem prova separada.

Pare na primeira falha. Logs: `%LOCALAPPDATA%\UaiRelatorios\events.log`.
Não compartilhe `standalone-settings.bin`, `monthly.bin` nem senhas.
