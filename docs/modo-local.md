# Modo local 0.2.0

## Alteração de arquitetura

O aplicativo deixou de usar ativação, heartbeat, upload HTTP, cookie e banco
central. `State` protege configurações com DPAPI CurrentUser. `LocalDelivery`
coordena agendamento, persistência e envio; `SmtpReportMail` usa MailKit 5.0.0 com
MimeKit.Core 5.0.0. `Capture` mantém a consulta restrita ao IP configurado e o
extrator Lexmark aprovado. `Updater` seleciona pacote local, sem consultar API.

Backend, painel e Docker Compose antigos foram preservados no repositório, sem
ser implantados ou executados. As instruções antigas estão em servidor-legado.md.

## Segurança e estado

SMTP exige TLS em 465 ou STARTTLS obrigatório em 587. Nenhuma validação de
certificado foi desativada. Sem protocolos de autenticação/criptografia próprios.
[Referência MailKit](https://mimekit.net/docs/html/M_MailKit_Net_Smtp_SmtpClient_Connect_2.htm).
Credenciais não entram em argumentos, URLs, instalador ou logs.

Uma pendência por vez: PREPARED → SENDING → finalizada. Falha antes de SENDING
mantém PREPARED, com backoff de 2 a 60 minutos. Falha após iniciar transmissão,
ou reinício encontrado em SENDING, resulta em UNKNOWN: requer conferência humana.
O journal é persistido antes da transmissão. SMTP não fornece garantia universal
de exatamente uma entrega; confirmação perdida exige revisão, não reenvio cego.

Horário de Brasília; dias 29–31 ajustados ao último dia quando necessário.
Meses sem execução são agrupados, mas nunca se reconstrói consumo histórico.
Leitura pendente com mais de 24h é recolhida novamente antes do envio. Contador
que diminui ou identidade divergente bloqueiam a tentativa.

Um PDF pendente de até 3 MiB, dez PDFs locais recentes e log rotativo de ~1 MiB
mais cópia anterior. Sem fila ilimitada por mês perdido. Histórico de resultado
mensal guarda o cursor e o último resultado, não um painel histórico completo.

## Migração / remoção

0.1 permanece disponível. O instalador 0.2 usa o mesmo AppId e diretório, mas a
configuração local tem arquivo distinto. Na primeira abertura da nova versão,
configure a impressora/e-mail; não importa nem reutiliza credenciais da antiga API.
Arquivos 0.1 são preservados durante atualização; remoção completa os apaga.
Se alguém utilizou um servidor 0.1 real, sua revogação remota deverá ser feita pelo
administrador separadamente. O novo desinstalador não acessa esse servidor.

## Pendências reais

- Instalação, DPAPI, execução na bandeja e ao login: Windows real.
- PDF, navegação nos frames e contador: impressora real.
- SMTP real depende da conta/provedor; testes não enviam mensagens externas.
- Atualização assinada depende do certificado do editor e dois pacotes Windows.
- Serviço antes do login, OAuth SMTP, Ricoh e Brother: não implementados.
- Execução por um usuário Windows designado por loja; duas contas configuradas
  independentemente podem enviar duas vezes, pois não há coordenação central.
