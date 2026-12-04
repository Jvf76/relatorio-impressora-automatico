> Histórico da arquitetura centralizada 0.1. O fluxo atual é [modo local 0.2](modo-local.md).

# Implementação LAB 0.1.0

## Componentes

- Spring Boot 3.5 / Java 21: API, login administrativo com cookie/CSRF, ativação,
  autenticação individual dos coletores, PDFs e agendamento.
- PostgreSQL 16: tabelas store, collector, activation, report, delivery, audit,
  rate_limit e release; migração V1; índice por loja/data e paginação de 25 itens.
- React/TypeScript: lojas, configuração mensal, relatórios, ativação, revogação,
  histórico de envios e publicação de atualizações. Sem dados de demonstração.
- C#/.NET 10 WinForms: bandeja, ativação, captura WebView2, PDF, fila protegida e atualização.
- Inno Setup: instalação por usuário, inicialização ao login, .NET autocontido,
  WebView2 privado, atalhos e desinstalação. Não instala componente de acesso remoto.

## Coleta

Somente GET para o IP privado configurado, sem navegação para outros servidores,
sem downloads, pop-ups ou permissões do navegador. Percorre no máximo oito páginas
por coleta procurando links de relatórios/estatísticas. Lê frames da mesma origem.
HTTPS da impressora também exige certificado válido; impressoras que só oferecem
HTTP usam HTTP apenas dentro da rede local, sem transmitir credenciais administrativas.

Extrai somente a seção Lexmark aprovada, com modelo e série obrigatórios. Não usa
“Contagem pág.” nem outro Total próximo como substituto. Formatos ambíguos falham.
O PDF reformatado preserva o texto da seção e acrescenta identidade/horário; não é
apresentado como o Relatório de ativo original. Conteúdo longo demais falha em vez
de ser truncado. A paginação física ainda precisa ser comprovada em Windows.

Heartbeat ~60–70 s; coleta ~60–64 min; retentativas com backoff até 32 min.
PDF limitado a 3 MiB; requisição de coleta limitada a 4,5 MB, incluindo chunked.
A fila DPAPI tem até 100 itens/100 MiB e sete dias, descartando vencidos com evento.
Dez PDFs locais ficam disponíveis para conferência, além da fila protegida.
Modelo/série/nome da loja vêm do cadastro administrativo após heartbeat.

## Ativação e atualização

Token aleatório de 256 bits, hash SHA-256 no servidor, dez minutos, uso único,
limite por origem. Prova da instalação criada no Windows e persistida por DPAPI
antes do envio permite recuperar resposta perdida. A mesma loja mantém o registro
do coletor após revogação/reinstalação autorizada. Nunca copia identidade por código público.

Identidade/segredo não são enviados em URL nem registrados. Autenticação dos
coletores por Bearer individual; somente hash persistido no servidor. Atualizador
não reutiliza credencial na URL de download. Pacote precisa de Authenticode
confiável e editor previamente fixado no build, além de SHA-256 e tamanho.
O LAB sem editor configurado bloqueia atualização. Validação real de assinatura,
troca de versão e recuperação de instalação interrompida continuam pendentes.
Inno fornece substituição de arquivos; não alegamos rollback transacional completo
comprovado. Cadastro fica fora da pasta de aplicação e não é removido em atualização.

## E-mail e tempo

Envio pelo servidor, uma entrega automática por loja/competência, fuso
America/Sao_Paulo. Documento contém contador acumulado, não consumo mensal.
Não inventa leitura na virada do mês se o PC estiver desligado. Idade máxima
configurável por loja (1–168 h). Pendência de um mês antigo não é enviada como se
fosse leitura daquele mês; precisa de tratamento administrativo posterior.
Falha SMTP pode ser posterior à entrega: estado UNKNOWN não repete automaticamente.
Administrador pode confirmar reenvio após conferir o destino, com risco explícito
de duplicação. Nenhum e-mail real foi enviado nos testes.

## Endpoints

Admin (login + ADMIN): `/api/stores`, `/api/stores/{id}`, subrotas `activation`
e `revoke`, `/api/reports?storeId=...&page=...`, `/api/reports/{id}/pdf`,
`/api/deliveries`, `/api/deliveries/{id}/retry?confirmed=true`, `/api/release`.
Login/logout: `/api/csrf`, `/api/login`, `/api/logout`, `/api/me`.
Coletor: `/api/collector/activate`, `heartbeat`, `reports`, `release`, `unregister`.
Autorização de coletor nunca depende da sessão administrativa; CORS não é liberado.
CSRF continua obrigatório nas mutações administrativas.

## Limites atuais

- Não validado com firmware da impressora real, nem execução Windows.
- Ricoh SP3710, Ricoh 4510 e Brother ainda sem adaptadores; não alegamos suporte.
- Coletor por sessão de usuário, não serviço 24h; usuário precisa estar conectado.
- Painel possui uma conta administrativa configurada, não gestão multiusuário.
- PDFs armazenados no PostgreSQL sem retenção automática nesta versão; acompanhar
  crescimento e fazer backup. Não há dimensionamento para número declarado de lojas.
- Envio real depende de SMTP, destinatários e data a definir.
- Sem certificado do editor, atualização fica indisponível; não há bypass.
- Novos instaladores devem acompanhar correções de segurança do WebView2 privado.
- O servidor deste projeto não foi implantado nos serviços existentes da VM.
