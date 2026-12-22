# waveod-app

Editor Android para o firmware waveod (Sonicake Matribox II Pro / QME-200), por USB.

- Lista os 240 presets; toque abre, segurar apaga.
- Editor da cadeia: liga/desliga cada bloco, troca o modelo, move, remove e adiciona blocos, cenas A-D, volume, BPM, nome.
- Cada bloco abre seus ajustes (barras e listas, com o valor formatado pelo próprio pedal; segurar o nome volta ao padrão).
- Gravar no preset escolhido.

O app abre em **modo Demo** (um pedal em memória, com presets, blocos e modelos reais do firmware): dá para mexer em tudo sem o pedal. O botão no topo da lista conecta ao pedal real por USB.

Fala o mesmo protocolo SysEx do waveod Studio (RIG / BLOCK / CATALOG / EDIT). `vectors/` guarda pacotes reais do firmware
emulado; o workflow confere o protocolo contra eles antes de compilar o APK (Actions > artifact `waveod-app-debug`).

Não testado em pedal real. Faça backup dos presets antes de editar. Ainda fora do app: GLOBAL, Setlist, IRs/Clones, bateria.
