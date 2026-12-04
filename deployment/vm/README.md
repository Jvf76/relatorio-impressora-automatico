# Preparação da VM

Instalação inicial isolada: API Spring Boot em 127.0.0.1:18081, cluster PostgreSQL
próprio em 127.0.0.1:55440, frontend servido pelo Nginx existente. Sem Docker,
sem edição de serviços ou bancos do Uai Suporte. E-mail desativado por padrão.

O pacote inclui Java, JAR, frontend compilado, script e manifesto SHA-256.
Execute install.py com sudo em terminal interativo. Informe e-mail válido para
avisos do certificado Let's Encrypt e defina a senha administrativa (mínimo 8
caracteres), confirmando-a. Usuário do painel: admin. Não é a senha SMTP.
O hash bcrypt é calculado por stdin, sem senha em argv ou arquivo. Configuração
com segredos em /etc/uai-printers/server.env, somente root, lida pelo systemd.

O instalador faz backup de /etc/nginx em /var/backups/uai-printers/DATA/nginx,
adiciona apenas uai-printers.conf, testa nginx -t antes de reload, usa certbot
webroot sem reescrever virtual hosts existentes. Requer DNS correto e acesso
externo à porta TCP 80 para validação HTTP-01 e 443 para painel/coletores.
Não altera firewall. A renovação mantém o caminho ACME e recarrega o Nginx.

API: limite de memória 768 MiB, heap Java 384 MiB, CPU equivalente a um núcleo.
Banco: limite de memória 384 MiB, buffers 64 MiB e 30 conexões.
Esses são limites configurados, não medições ou garantias de capacidade.

## Estado após falha

Não repita cegamente: o script recusa sobrescrever instalação parcial. Serviços
e banco próprios podem ter sido criados antes da falha. Em falha de certificado,
o host HTTP permanece apenas com ACME, demais caminhos 404. Em falha de nginx -t,
o host candidato é retirado ou volta à configuração HTTP; sites anteriores não
são substituídos. Não há promessa de rollback integral do provisionamento.

Diagnóstico: sudo journalctl -u uai-printers -u uai-printers-db --no-pager -n 60.
Não compartilhe server.env nem senhas. Não restaure o backup completo do Nginx
sobre alterações posteriores: compare e restaure apenas o arquivo necessário.

Parar: sudo systemctl stop uai-printers uai-printers-db
Iniciar: sudo systemctl start uai-printers-db uai-printers
Reiniciar API: sudo systemctl restart uai-printers

## Limites desta entrega

12 testes backend passaram com banco temporário isolado e frontend compilou.
Execução privilegiada, certificado e conectividade externa ainda não validados.
Painel/API reaproveitados oferecem lojas, ativação, leituras e histórico de envios.
Coleta sob demanda de todas as lojas, PDF único consolidado e adaptação do app
0.2.1 local ao servidor ainda são próximos trabalhos; não estão concluídos nesta
preparação. Nenhum envio real ou instalação Windows é realizado pelo script.
Backup periódico do banco e retenção precisam ser configurados antes de produção.

## Verificação após execução administrativa — 04/12/2026

Serviços uai-printers, uai-printers-db e nginx ativos. Banco em
127.0.0.1:55440; API em loopback:18081. HTTPS direto da VM ao domínio
retornou 200 no painel e /api/csrf, com validação TLS habilitada.
/api/stores sem login retornou 401. Certificado apresentado inclui
relatorioimpressoras.uaitelecom.com.br no SAN. Testes diretos usaram
curl --noproxy '*'; a rota padrão do curl apresentou certificado incompatível,
não usado como evidência de sucesso nem contornado com -k.
Login em navegador externo, SMTP e coleta Windows ainda pendentes.
