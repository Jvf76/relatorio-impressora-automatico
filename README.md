# Uai Relatórios de Impressoras

Coleta nas lojas por aplicativo Windows; painel e servidor independentes do Uai
Suporte em https://relatorioimpressoras.uaitelecom.com.br.

## Uso do laboratório central

1. Entre no painel com a conta administrativa.
2. Cadastre loja, modelo exato e série.
3. Gere a autorização de vínculo da loja (uso único, validade de 10 minutos).
4. Instale o LAB 0.3.3 no Windows autorizado. Informe IP da impressora e autorização.
5. Mantenha o coletor executando na bandeja; minimizar ou fechar a janela não
   encerra a coleta. Ele inicia ao login do usuário que instalou o aplicativo.
6. No painel, clique em **Coletar todas as lojas agora**. Aguarde os resultados
   por até cinco minutos; depois baixe o PDF consolidado. Na tela principal aparecem
   apenas os envios aceitos pelo SMTP. Em cada loja, use **Gerenciar → Histórico de
   coletas** para consultar tentativas, resultados e falhas.
7. Para escolher um horário, use **Gerenciar → Agendar coleta** na loja. Informe
   dia do mês, hora e minutos de Brasília. Repete mensalmente; sábado e domingo
   passam para a segunda-feira seguinte. Informe o destinatário do relatório automático
   e confira as próximas seis datas no formulário. Após a coleta, o servidor envia o PDF.
8. O envio manual continua disponível para coletas solicitadas manualmente.
   SMTP precisa estar configurado
   pela TI no servidor; o instalador não leva senha de e-mail.

O relatório é um único PDF, com quantas páginas forem necessárias. Leituras
faltantes ficam explícitas. Contadores são acumulados, não consumo mensal.
Somente Lexmark MX511de está habilitada: **Lados monocromáticos impressos → Total**.
Ricoh e Brother aguardam validação eletrônica. Não use o contador geral no lugar.

## Executar em desenvolvimento

Backend: Java 21, Maven e PostgreSQL 16. Frontend: Node compatível com Vite 7.
Coletor: .NET SDK 10, build Windows x64 e WebView2 privado.

```sh
cp .env.example .env # preencher valores locais sem versionar segredos
# Docker Compose: certificados próprios em .local/tls/server.crt e server.key
docker compose up --build -d
```

Alternativamente, exporte as variáveis de .env e execute `mvn -f backend/pom.xml
spring-boot:run`; API padrão em 127.0.0.1:8081. Compile o painel:

```sh
npm --prefix frontend ci
npm --prefix frontend run build
```

Sirva frontend/dist via proxy HTTPS com /api/ para o backend. Os cookies exigem
HTTPS por padrão. Não desative verificação TLS em produção.

Instalação da VM e atualização com backup: [deployment/vm](deployment/vm/README.md).
O pacote update.py atualiza somente API/painel, com migração aditiva e backup.

## Testes

```sh
scripts/test-backend.sh # banco temporário isolado, porta 55439
dotnet run --project collector/PolicyTests
node --test tests/*.test.cjs
npm --prefix frontend run build
CHROMIUM_PATH=/caminho/chromium node tests/browser/batches.mjs
```

## Publicação Windows

```sh
export DOTNET=/caminho/dotnet
export WEBVIEW_DIR=/caminho/runtime-oficial-extraido
export WEBVIEW_CAB=/caminho/runtime-oficial.cab
export ISCC=/caminho/InnoSetup/ISCC.exe
export WINEPREFIX=/caminho/prefixo-wine
scripts/build-windows.sh
```

O instalador inclui .NET e WebView2; LAB ainda sem assinatura Authenticode.
As versões anteriores permanecem preservadas. Não se instala automaticamente.
Versão 0.3.0 pausa o envio local e pede vínculo ao servidor; preserva configuração
anterior. Credencial central e pendência ficam protegidas por DPAPI CurrentUser.
A desinstalação central requer comunicação para revogar o coletor antes de remover
dados. Não copie arquivos .bin entre computadores.

Detalhes do fluxo, endpoints, equipamentos de referência e limitações:
[coleta central](docs/coleta-central.md). O modo local 0.2.1 permanece documentado
em [modo local](docs/modo-local.md). A coleta central já foi confirmada em Windows; a recorrência mensal e a troca de IP
ainda precisam de validação no equipamento real.
