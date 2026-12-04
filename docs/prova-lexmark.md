# Prova inicial — Lexmark MX511de

## Evidências disponíveis

A página web é composta de frames. Salvar somente o HTML raiz não trouxe o conteúdo dos frames. O painel remoto mostrado estava desativado e usa um Applet VNC; sua ativação não é requisito da prova.

A documentação consultada descreve impressão do Relatório de ativo e visualização de alguns relatórios web, mas não estabeleceu uma exportação digital do relatório original. O usuário aceitou a página de Estatísticas do dispositivo como alternativa, contendo o total monocromático requerido.

Uma leitura do total por mídia coincidiu com a leitura de um Relatório de ativo. Isso ainda não comprova equivalência permanente. A Contagem pág. de Informações do dispositivo apresentou valor diferente e não deve ser usada como substituto.

## Preparação

Confirmar Windows 10/11, IP local atual, presença ou ausência de autenticação no painel e permissão para consulta. Informar IP/credenciais somente na configuração local; não embutir no instalador ou no código. Não acessar outros dispositivos.

## Critérios da primeira entrega executável

- Interface com endereço da impressora, identificação da loja e Gerar relatório.
- Consulta somente leitura, com timeout e tamanho máximo de resposta.
- Localização explícita de Lados monocromáticos impressos → Total, diferenciando totais de trabalhos, folhas, lados selecionados e cópias.
- Impressora identificada por modelo e série; impedir reutilização silenciosa de leitura de outro equipamento.
- PDF legível da seção necessária com identidade e data da coleta, sem menus desnecessários ou conteúdo de terceiros.
- Se não for possível preservar o conteúdo em uma página, informar a limitação, sem cortar dados ou inventar o documento.
- Não imprimir em papel, enviar e-mail, alterar configuração ou instalar serviço automaticamente na prova.

## Validação em etapas

1. Conferir pacote e hash do coletor quando disponível.
2. Executar manualmente em Windows autorizado na rede da impressora.
3. Gerar documento e comparar campo/valor com a página web no mesmo período, registrando impressões concorrentes.
4. Conferir ausência de dados: erro claro e nenhum PDF apresentado como válido.
5. Testar impressora indisponível e interrupção da rede.
6. Aprovar formato antes de automatizar armazenamento/envio.

A VM de desenvolvimento não tem conectividade comprovada com a impressora. Testes com HTML de exemplo serão identificados como simulados e não equivalem a uma coleta real. Não solicitar HAR completo contendo cookies/credenciais.
