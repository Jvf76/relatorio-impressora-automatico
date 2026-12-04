# Arquitetura anterior — não necessária no modo local 0.2

Registro histórico da versão 0.1. Não execute estes passos para o aplicativo local.

# Uai Relatórios de Impressoras

Coletor Windows e painel web independentes do Uai Suporte. Um computador por loja
consulta a impressora local e envia um PDF ao servidor por HTTPS. O servidor faz
o envio mensal por e-mail. Não é necessário publicar a impressora na internet.

A versão LAB implementa a coleta da seção **Lados monocromáticos impressos →
Total** da Lexmark MX511de. A navegação no firmware real ainda precisa de teste.
Os adaptadores Ricoh e Brother ainda não estão implementados.

## Servidor

Requisitos: Docker com Compose, certificado TLS válido para o endereço escolhido,
uma senha administrativa forte e uma senha exclusiva do banco.

```sh
cp .env.example .env
mkdir -p .local/tls
```

Preencha `.env`. Para gerar `ADMIN_PASSWORD_HASH`, com Java 21 e Maven no PATH:

```sh
scripts/password-hash.sh
```

O comando solicita a senha sem exibi-la e retorna somente o hash bcrypt. Coloque
o hash **entre aspas simples** em `.env`, preservando os caracteres `$`.
Nunca versionar esse arquivo. Mantenha `MAIL_ENABLED=false` durante a prova.

Coloque o certificado e a chave TLS em `.local/tls/server.crt` e
`.local/tls/server.key`, respectivamente. A chave deve ser legível somente pelo
responsável pela implantação. Certificados de laboratório precisam de CA
confiável nos computadores, sem ignorar validação TLS.

```sh
docker compose up -d --build
docker compose logs --tail=100 backend
docker compose stop
docker compose start
```

Por padrão, o painel fica em HTTPS na **porta 8444 somente em localhost**. Antes
de habilitar acesso das lojas, configure DNS/certificado, `LAB_BIND_IP` e firewall
para a origem autorizada. Não interfere nas portas 80/443 do Uai Suporte.
PostgreSQL e API não publicam portas no host.

Entre com `ADMIN_LOGIN` e a senha correspondente ao hash. Cadastre loja, modelo e
série; gere uma ativação e utilize-a no coletor. E-mail, dia, hora (Brasília) e
idade máxima da leitura são configurados por loja.

Para envio real, configure SMTP com STARTTLS e certificado válido em `.env` e só
então habilite `MAIL_ENABLED=true` e o agendamento da loja. O servidor não envia
leitura ausente, antiga ou com alerta de contador decrescente. Consulte **Envios**.
Uma entrega `UNKNOWN` exige conferir o destino antes de solicitar reenvio.

## Desenvolvimento

Java 21, Maven, Node 24, PostgreSQL 16 e .NET SDK 10 para o coletor.

```sh
# Banco próprio de desenvolvimento, nunca o banco do Uai Suporte.
export DATABASE_URL='jdbc:postgresql://127.0.0.1:5434/printers'
export POSTGRES_USER=printers
# Defina POSTGRES_PASSWORD e ADMIN_PASSWORD_HASH no ambiente local seguro.
export COOKIE_SECURE=false # somente desenvolvimento local HTTP
mvn -f backend/pom.xml spring-boot:run
```

Em outro terminal:

```sh
npm ci --prefix frontend
npm run dev --prefix frontend
```

Abra `http://localhost:5173`. O Vite encaminha `/api` para `127.0.0.1:8081`.
Não exponha o servidor de desenvolvimento à internet.

## Aplicativo Windows

Instale o pacote LAB no usuário que utilizará o computador da loja. O instalador
inclui .NET e WebView2 privado. Na primeira abertura informe servidor HTTPS, IP
local da impressora, loja e token temporário fornecido pelo painel. O coletor
protege o cadastro com DPAPI do usuário Windows e o reutiliza nas próximas aberturas.

O aplicativo inicia **ao entrar na conta do Windows**, fica na bandeja e coleta
aproximadamente a cada hora. Nesta versão ele **não é serviço Windows**: com o PC
desligado ou sem usuário conectado não há coleta. O servidor usa a última leitura
válida e aguarda uma nova se ela estiver antiga demais.

Use **Coletar agora** para a prova e **Abrir último PDF** para conferir o contador.
Para desinstalar, saia pela bandeja e use Aplicativos Instalados. A remoção exige
comunicação com o servidor para revogar o cadastro; falhas preservam os dados para
nova tentativa. Atualizar por cima mantém o cadastro.

### Compilar o instalador

```sh
dotnet publish collector/PrinterCollector -c Release -r win-x64 --self-contained true -o artifacts/app
```

Para incluir WebView2 e gerar Inno Setup no Linux:

```sh
export WEBVIEW_DIR='/caminho/para/runtime-oficial-extraido'
export WEBVIEW_CAB='/caminho/para/runtime-oficial.cab'
export ISCC='/caminho/InnoSetup/ISCC.exe'
export WINEPREFIX='/caminho/prefixo-wine'
scripts/build-windows.sh
```

A origem e os hashes do runtime estão em `deployment/webview2-provenance.json`.
O script verifica a integridade. O pacote LAB não é assinado como produto final.

## Atualização pelo aplicativo

O botão **Verificar atualização** consulta a versão publicada no painel,
verifica HTTPS, tamanho, SHA-256, Authenticode válido e certificado do editor
fixado na compilação. Não aceita downgrade pelo atualizador.

Antes de habilitar, a TI precisa definir o certificado de assinatura e compilar
com `UPDATE_PUBLISHER_SHA256` (SHA-256 do certificado DER). Assine os instaladores,
valide em Windows e publique versão, URL HTTPS, tamanho e hash no painel.
**Sem esse certificado, o LAB bloqueia a atualização.** Não há fallback sem assinatura.
A atualização usa o mesmo assistente e preserva `settings.bin`; o usuário não
precisa baixar e reinstalar o coletor manualmente.

## Testes

```sh
scripts/test-backend.sh # PostgreSQL temporário, porta local 55439; Java/Maven necessários
npm test --prefix frontend
npm run build --prefix frontend
dotnet run --project collector/PolicyTests
dotnet build collector/PrinterCollector -c Release
cd frontend
npx playwright install chromium
npx playwright test
```

O teste de backend recusa banco que não seja `printers_test`. Ele cria e remove
seu próprio cluster temporário. Consulte [arquitetura e limites](docs/implementacao.md)
e [roteiro de laboratório](docs/teste-laboratorio.md).
