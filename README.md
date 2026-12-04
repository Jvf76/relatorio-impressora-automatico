# Uai Relatórios de Impressoras — modo local

Aplicativo Windows independente do Uai Suporte. **Não precisa de painel web,
servidor central, domínio HTTPS ou token de ativação.**

Um PC da loja consulta a impressora, guarda um PDF e envia o relatório mensal
usando a conta de e-mail configurada. O provedor de e-mail continua necessário;
SMTP não é um servidor próprio a implantar.

## Instalar e configurar

1. Instale `UaiRelatorios-Setup-0.2.1-Lab.exe` no usuário Windows que utiliza o PC.
2. Abra Uai Relatórios e informe loja, IP local da impressora e número de série.
3. Sem configurar e-mail, já é possível salvar e usar **Coletar PDF agora**.
4. Confira o PDF em **Abrir pasta de relatórios**, comparando com a impressora.
5. Para envio mensal, configure host SMTP do provedor, porta 587 (STARTTLS) ou
   465 (TLS), usuário, senha de aplicativo, remetente e destinatário.
6. Escolha dia (1–31) e hora de Brasília. Em meses curtos, o último dia é usado.
7. Marque **Autorizar envio mensal automático** e confirme o destinatário.

O envio fica **desativado por padrão**. O aplicativo não pede senha de e-mail para
apenas coletar PDF. Use uma conta apropriada para esse envio; provedores que
exigem exclusivamente OAuth sem SMTP autenticado por senha de aplicativo ainda
não são suportados. Não envie credenciais pelo GitHub ou por esta conversa.

O primeiro adaptador é Lexmark MX511de: seção **Lados monocromáticos impressos →
Total**. O firmware real ainda precisa ser validado. Ricoh e Brother permanecem
pendentes; não são substituídos silenciosamente por um contador genérico.

## Funcionamento diário

- Inicia ao entrar na conta do Windows e fica perto do relógio.
- Fechar a janela mantém o aplicativo na bandeja; **Sair** pausa coleta e envio.
- Precisa de PC ligado, usuário conectado e impressora acessível para coletar.
- Envio também exige internet e acesso ao provedor SMTP.
- Se o horário passar com o PC desligado, verifica o atraso na próxima abertura.
- A coleta é atual, com horário real. Nunca apresenta contador atual como leitura
  histórica do fechamento de um mês passado.
- Meses perdidos são agrupados em uma pendência com indicação de atraso.
- Falha antes da transmissão é tentada novamente com intervalos crescentes.
- Entrega incerta fica bloqueada até **Conferir entrega incerta**; consulte o
  destinatário antes de autorizar reenvio para evitar duplicação.

## Arquivos locais e remoção

Em `%LOCALAPPDATA%\UaiRelatorios`:

- `standalone-settings.bin`: configuração protegida com DPAPI do usuário Windows.
- `monthly.bin`: estado mensal e, quando necessário, um PDF pendente, também protegido.
- `reports`: até dez PDFs recentes para conferência.
- `events.log`: códigos de diagnóstico, sem senha, mensagem SMTP ou token.

Não copie arquivos `.bin` para outro PC: a proteção é vinculada ao Windows/usuário.
Saia pela bandeja antes de desinstalar. A desinstalação remove configuração e
relatórios locais, sem depender de rede. Atualizações preservam esses dados.

## Atualizar o aplicativo

Use **Instalar atualização a partir de arquivo** para escolher um pacote recebido
pela TI, pendrive ou pasta compartilhada. O app valida assinatura Authenticode,
editor fixado na compilação, identidade do produto e versão mais recente antes
de executá-lo. Exibe o SHA-256 do arquivo verificado.

**O LAB ainda não possui editor de atualização configurado e bloqueia essa ação.**
A TI precisa definir o certificado, compilar com `UPDATE_PUBLISHER_SHA256`, assinar
o próximo instalador e validar o fluxo em Windows. Não existe bypass de assinatura.
Também é possível testar uma atualização LAB manualmente pelo assistente, sem
primeiro desinstalar; a preservação real ainda precisa de teste Windows.

## Desenvolvimento e testes

Requisitos: .NET SDK 10. Não é necessário Java, PostgreSQL ou Node para executar
ou compilar o aplicativo local.

```sh
dotnet restore collector/PrinterCollector
dotnet build collector/PrinterCollector -c Release
dotnet run --project collector/PolicyTests
node --test tests/*.test.cjs # testes opcionais do extrator JavaScript
```

Para publicar Windows x64 autocontido:

```sh
dotnet publish collector/PrinterCollector -c Release -r win-x64 --self-contained true -o artifacts/app
```

Para gerar o instalador completo com WebView2 privado pelo Inno Setup no Linux:

```sh
export WEBVIEW_DIR='/caminho/runtime-oficial-extraido'
export WEBVIEW_CAB='/caminho/runtime-oficial.cab'
export ISCC='/caminho/InnoSetup/ISCC.exe'
export WINEPREFIX='/caminho/prefixo-wine'
scripts/build-windows.sh
```

O instalador inclui .NET, WebView2 e licenças, sem senhas ou conta SMTP embutida.
A origem/hash do runtime estão em `deployment/webview2-provenance.json`.

O código antigo de servidor/painel foi preservado como histórico, mas não integra
nem é necessário no fluxo local. Consulte [limitações e arquitetura atual](docs/modo-local.md).
