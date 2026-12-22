# waveod-app

Controle remoto Android para o firmware waveod (Sonicake Matribox II Pro / QME-200).
Mostra o display do pedal (480x272) no celular e envia toque, os 16 botões e os giros de MENU/K1/K2/K3,
então todas as telas e edições do firmware ficam disponíveis. Fala o mesmo protocolo SysEx do waveod Studio.

- Conecte o pedal por USB (cabo OTG) e abra o app.
- O APK sai em Actions > Android APK > artifact `waveod-app-debug` (assinado em debug, para instalar direto).
- `vectors/` guarda pacotes reais capturados do firmware emulado; o workflow testa o protocolo contra eles.

Não testado em pedal real. Faça backup dos presets antes de editar.
