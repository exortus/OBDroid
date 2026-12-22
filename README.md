# OBDroid

App Android (Kotlin + Jetpack Compose) que se conecta por Bluetooth a um adaptador OBD2 ELM327 e mostra dados do carro em tempo real: painel com mostradores, computador de bordo com consumo estimado, leitura de falhas e gravação de viagens em CSV.

Criado e testado em um **Toyota Etios Sedan XS 1.5 automático (2018)**. Outros carros devem funcionar, mas cada veículo responde a um conjunto diferente de PIDs.

## Recursos

- **Painel:** mostradores de rotação e velocidade, temperatura do motor, tensão da bateria, nível do tanque, percentual de etanol, correção de combustível e consumo.
- **Alertas** visuais para temperatura alta, bateria fora do normal, combustível baixo e correção de combustível elevada.
- **Modo direção:** tela preta com números grandes (velocidade, rotação, consumo, média e autonomia).
- **Viagem:** distância, tempo, combustível usado, consumo médio e instantâneo, autonomia estimada, com fator de calibração.
- **Falhas:** leitura e limpeza de códigos de falha (DTCs), com descrição em português dos códigos mais comuns, e status dos monitores de emissões.
- **PIDs:** descobre e lista tudo o que o carro responde, com o valor atual de cada PID, e permite copiar o relatório.
- **Gravação em CSV** dos dados de uma viagem, salvo na pasta Downloads.
- Reconexão automática ao último scanner usado, tema escuro e claro, modo paisagem.

## Como o consumo é calculado

O consumo é uma **estimativa**. O app combina o fluxo de ar (MAF), o lambda e o percentual de etanol informado pela ECU para calcular litros por hora, e soma ao longo da viagem. Para melhorar a precisão, calibre o fator na aba Viagem: encha o tanque, zere a viagem, rode, encha de novo e informe os litros da bomba. O adaptador precisa ter ficado conectado durante todo o período.

Se o carro não informar algum PID (por exemplo, o percentual de etanol), o app usa um valor padrão e o resultado fica menos preciso.

## Requisitos

- Adaptador **ELM327 Bluetooth Classic (SPP)**, pareado antes nas configurações do Android. Adaptadores BLE não são suportados.
- Android Studio recente para compilar.
- Celular Android. O emulador não tem Bluetooth.

## Como compilar

1. Clone o repositório e abra a pasta no Android Studio.
2. Aguarde o sync do Gradle terminar.
3. Conecte o celular por USB com a depuração USB ativada e clique em Run.

Para gerar um APK: **Build → Generate App Bundles or APKs → Generate APKs**.

## Permissões

O app usa Bluetooth para falar com o adaptador. Em Android 12 ou mais novo pede `BLUETOOTH_CONNECT` e `BLUETOOTH_SCAN`. Em versões mais antigas pede a permissão de localização, que o Android exige para Bluetooth. Os dados ficam só no celular, e o app não usa internet.

## Estrutura

- `MainActivity.kt`: telas e fluxo do app.
- `Ui.kt`: componentes visuais (mostradores, cartões, modo direção).
- `ObdConnection.kt`: conexão Bluetooth, comandos ELM327, catálogo de PIDs e códigos de falha.
- `Trip.kt`: leituras ao vivo, cálculo de consumo, viagem e gravação em CSV.

## Avisos

- Não mexa no celular enquanto dirige. Use o modo direção apenas para consulta rápida.
- Apagar códigos de falha também reinicia os monitores de emissões. Só faça depois de resolver o problema.
- Use por sua conta e risco. O projeto não tem relação com a Toyota nem com nenhum fabricante de adaptadores.

## Screenshot
<img width="720" height="1600" alt="image" src="https://github.com/user-attachments/assets/c6281cb2-d468-4f9e-9ad3-b98215865aa5" />


## Licença

Veja o arquivo `LICENSE`.
