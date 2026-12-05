# Página de envios, histórico por impressora e aplicativo LAB 0.3.3

## Painel

A página principal lista apenas collection_batch com status SENT. Usa sent_at,
destinatário e Ver envio. SENT significa aceite pelo SMTP, não confirmação de
leitura ou recebimento na caixa do destinatário. Solicitações, fila e falhas não
aparecem nesta listagem. O botão de coleta manual continua disponível.

Gerenciar → Histórico de coletas em cada loja mostra somente tarefas daquela
impressora: solicitação, resultado de coleta, contador/data, estado de envio e
erros. Ver coleta preserva detalhe/PDF e envio manual quando aplicável. O menu
PDFs coletados mantém o acesso aos relatórios individuais já recebidos, incluindo
registros que não pertencem a uma coleta consolidada. Nenhum dado foi removido.

GET /api/batches passa a aceitar sentOnly, storeId e page, com 25 registros por
página. Filtros no banco antes da paginação; histórico por loja usa o vínculo de
collection_task, sem retornar solicitações de outras lojas. Mesmas permissões
administrativas. Sem migration nova e sem alteração no SMTP/agendamento.

## Windows

A imagem enviada foi copiada sem alterações para Assets/uai-telecom.jpg e
incorporada ao assembly. Brand.cs carrega a imagem para o cabeçalho e cria o ícone
da janela/bandeja em memória, liberando o handle nativo. Não depende de URL remota.

Minimizar e fechar pelo X ocultam a janela e removem sua entrada da barra de
 tarefas, mantendo NotifyIcon, timer e comunicação do coletor. Abrir pelo menu ou
duplo clique restaura a janela. Sair no menu continua encerrando explicitamente o
coletor com confirmação; o aplicativo não pode coletar depois dessa saída.

O instalador preserva HKCU Run → executável com --background. Inicia automaticamente
no login do usuário que instalou, em segundo plano quando ativado. Não é um serviço
antes do login. A instalação por usuário e DPAPI CurrentUser não foram alteradas.
A configuração de inicialização pode ser desativada pelo próprio Windows/administrador;
o app não contorna essa decisão. Primeiro vínculo ainda aparece quando necessário.

## Verificação

45 testes backend passaram, incluindo filtragem antes da paginação, isolamento do
histórico por impressora e preservação de falhas. Chromium passou: listagem principal
somente de envios, histórico com erros, coleta manual, agendamento, modal, mobile e
SMTP desabilitado. Testes C# existentes passaram; compilação Windows sem erros.

Bandeja, restauração da janela, imagem e inicialização real ainda precisam ser
verificadas no Windows. Não foi instalado nenhum aplicativo remotamente. Atualizar
por cima da instalação anterior no mesmo usuário, sem desinstalar nem remover DPAPI.

## Artefatos

Instalador: `/home/agenda/entregas-impressoras/UaiRelatorios-Setup-0.3.3-Lab.exe`

Tamanho: 325383055 bytes.

SHA-256: `E5B7B155A9187524A678049B4B645AAC7A975905A76C34C45C8B2BD426785625`

Pacote do painel: `/home/agenda/entregas-impressoras/painel-envios-historico-20261205`.
