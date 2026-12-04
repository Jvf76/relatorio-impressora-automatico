# Relatório automático de impressoras

Projeto independente do Uai Suporte para coletar relatórios das impressoras das lojas e preparar seu envio mensal.

## Estado atual

Planejamento inicial. Ainda não há coletor executável, servidor, instalador ou envio automático implementado. Não é necessário instalar nada nesta etapa.

## Funcionamento previsto

Um coletor Windows por loja consulta uma impressora local e envia as leituras/documentos para um servidor central por HTTPS. Não há NAT nem acesso externo direto à impressora. O PC precisa estar ligado durante a coleta; o envio mensal será feito pelo servidor.

A primeira prova será com a Lexmark MX511de. O documento aceito é um PDF da seção relevante de Estatísticas do dispositivo, com identificação e horário da coleta. Não será apresentado como o Relatório de ativo original.

## Documentação

- [Escopo e arquitetura proposta](docs/escopo.md).
- [Primeira prova de coleta](docs/prova-lexmark.md).

Relatórios reais, credenciais e configurações das lojas não devem ser versionados. As instruções de execução serão adicionadas junto do primeiro componente executável.
