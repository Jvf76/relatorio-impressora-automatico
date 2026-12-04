> Histórico da arquitetura centralizada 0.1. O fluxo atual é [modo local 0.2](modo-local.md).

# Escopo acordado

Este documento registra o escopo. O estado implementado e as limitações do LAB
estão em [implementação](implementacao.md); itens propostos não são homologação.

## Requisitos confirmados

- Projeto, repositório e instalação independentes do Uai Suporte.
- Uma impressora e um PC coletor por loja; PC com acesso à impressora pela rede local.
- Sem NAT, VPN obrigatória ou publicação das impressoras na internet.
- PC pode ficar desligado fora do expediente. Ausência de leitura no fechamento deve ser indicada; nunca atribuir a um dado antigo uma data recente.
- Instalação gráfica e inicialização automática com o Windows na entrega futura.
- Envio mensal por e-mail. Dia, horário, destinatários, formato consolidado/individual e conta de envio ainda não definidos; envio desativado até configuração e teste autorizados.

## Componentes propostos

- Coletor C#/.NET: interface de configuração e serviço de coleta, credencial individual revogável protegida no Windows, fila limitada em disco e reconexão com backoff.
- Backend Java/Spring Boot e PostgreSQL: cadastro de lojas, impressoras, coletores, leituras, documentos e agendamentos.
- Painel React/TypeScript: administração autenticada, últimas leituras, documentos, falhas e acompanhamento de entregas.
- Captura de página/geração de PDF: biblioteca e empacotamento ainda sujeitos à prova técnica. Não presumir um endpoint de exportação de PDF da impressora.

## Documento por fabricante

| Equipamento | Referência fornecida | Campo requerido |
| --- | --- | --- |
| Lexmark MX511de | Estatísticas do dispositivo na web, alternativa aceita ao Relatório de ativo | Lados monocromáticos impressos → Total |
| Ricoh SP 3710SF | Página de manutenção | Contador do total → Total de páginas |
| Ricoh 4510 | Counter | Total |
| Brother de Paracatu | Configurações da impressora / Status do dispositivo | Contagem total de páginas |

Modelo exato da Brother, variantes Ricoh e método de obtenção digital devem ser confirmados. Aceitar a alternativa web da Lexmark não autoriza substituir silenciosamente os documentos dos outros modelos.

## Integridade e segurança

Consultar somente o equipamento configurado, sem varredura de rede ou comandos de impressão/configuração. Validar TLS onde disponível; não ignorar certificados. A página Lexmark apresentada usa HTTP local: registrar essa limitação e não enviar credenciais sensíveis por esse canal. Comunicação coletor-servidor deve usar HTTPS validado.

Capturas devem identificar impressora, loja, origem do campo, horário da coleta e de recebimento. Distinguir relógio da impressora do relógio do coletor/servidor. Tratar troca de impressora, diminuição de contador e falha de captura como ocorrências explícitas. Campo ausente não é zero. Não calcular consumo mensal até confirmar que isso é necessário e validar leituras de início/fim.

O PDF deve preservar o conteúdo extraído da página, sem confundir relatório gerado pelo coletor com documento original do firmware. Não copiar chaves, senhas, tokens, documentos impressos pelos funcionários ou configurações completas para logs.

## Ordem de implementação

1. Validar coleta e PDF de uma Lexmark no Windows autorizado.
2. Validar os demais modelos separadamente.
3. Construir persistência e painel.
4. Implementar agendamento e entrega com controle de duplicidade, retentativas e histórico.
5. Preparar instalador integrado e homologar em uma loja antes da expansão.
