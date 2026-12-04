# Prova de laboratório

Executar uma etapa por vez; parar na primeira divergência.

1. TI prepara HTTPS, conta administrativa e banco deste projeto separado.
2. No painel, cadastrar loja, modelo exato Lexmark MX511de e série; manter envio desativado.
3. Copiar instalador LAB, conferir SHA-256 fornecido e espaço livre (reserve 3 GB).
4. Instalar pelo assistente no usuário Windows da loja. Não executar na empresa sem autorização.
5. Gerar token no painel e ativar com servidor HTTPS e IP da impressora local.
6. Coletar agora. Conferir PDF contra a seção “Lados monocromáticos impressos → Total”
   no painel da mesma impressora, no mesmo intervalo sem impressão intermediária.
7. Confirmar identidade, hora e contador no painel central; baixar o PDF e conferir uma página.
8. Fechar janela: deve permanecer na bandeja. Reiniciar/entrar no Windows e confirmar
   retorno sem novo token. Sem login Windows, não esperar coleta nesta versão.
9. Simular indisponibilidade do servidor: nenhuma credencial deve ser apagada; leitura
   com identidade já conhecida fica na fila. Restaurar rede e verificar ausência de duplicação.
10. Somente após validar o documento, definir SMTP/destinatário/dia com a TI e fazer envio autorizado.
11. Prova de atualização requer dois pacotes assinados pelo mesmo editor fixado: rejeitar
    hash incorreto, pacote sem assinatura, editor diferente e versão antiga; aceitar versão
    nova preservando cadastro e fila. O LAB inicial sem pin deve informar indisponibilidade.
12. Sair pela bandeja e desinstalar: confirmar revogação e remoção do app/autorun/dados
    locais. Sem rede, a remoção deve parar preservando cadastro para nova tentativa.

Logs locais: `%LOCALAPPDATA%\UaiRelatorios\events.log` (códigos sem segredos).
Servidor: `docker compose logs --tail=100 backend`.
Não enviar `settings.bin`, arquivos da fila, tokens, cookies ou segredos de SMTP.
