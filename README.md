# DeskDock 3.0

Landscape Android desk display (min API 26). Native measured layouts replace the manually positioned Canvas. DashboardController owns independent coroutine refresh jobs and publishes immutable StateFlow snapshots. Calendar Provider observer plus one-minute polling, Open-Meteo current and forecast cache, Android battery, Media3 RTSP full-screen session, work-hour dimming and optional rest, diagnostics and categorized settings.

The existing deskdock SharedPreferences name and keys are retained to avoid destructive migration. Existing RTSP credentials remain on-device. Debug APK is built directly from versioned sources; no source rewriting. Debug builds may require the same signing key for in-place upgrades.

CI: unit tests and assembleDebug, then upload APK. Device-specific camera and continuous operation still require physical validation.


## 3.2
Combined 3.1/3.2: adaptive meeting and imminent-meeting layouts, per-meeting progress, tomorrow preview, subtle context transitions, six accent colors and three surface themes, configurable module columns/order and per-module text scaling (75–125%). Tomorrow uses the local calendar day and UTC all-day dates. Device validation remains outstanding.


## 3.5
Adds exchange quote, heavy-rain forecast warning, RainViewer/OSM radar, timer, multiple RTSP cameras, thermal warning, national and optional São Paulo holidays, and opt-in Android boot/wake/screen sleep. Background activity launch and exact alarms depend on OS permission and device policy; screen timeout or optional explicitly authorized device-admin lock never bypasses the lock screen. Forecast warnings are not official civil-defense alerts. Radar is observational, coverage may be missing. Debug signing still varies across fresh runners.

Optional user-approved display-over-other-apps permission enables background dashboard launch where the OS permits it, without creating overlays or dismissing secure keyguard. Without it, newer devices receive a notification instead.


## 3.6
Persistent signing requires owner-provided Actions secrets (SIGNING.md). Settings-only backup excludes camera credentials, timer state and privileged automation. Camera vault uses Android Keystore AES/GCM. Crash history omits messages and credentials; repeated crashes activate recovery mode on next opening.

PC browser configuration: start an explicit 10-minute session on a trusted Wi-Fi LAN, type the 8-digit pairing code, edit only whitelisted display settings, then confirm changes physically on the phone. HTTP is not encrypted; no camera credentials, agenda content or privileged automation exposed. No Windows agent. GitHub Releases updater rejects mismatched package, version and signer, and requires Android installer confirmation. Device validation is pending.

## 3.7
Three dashboards with optional rotation and meeting priority; world clocks, local notes/reminders, work progress, Wi-Fi RSSI and periodic HTTPS network probe, RSS and optional football-data.org integration. No Windows agent. Football token is required; provider coverage/latency depends on account. New private note text, token, and feed URLs are not included in browser configuration or backups.

## 3.7.1
Browser setup listens on fixed TCP 8765 for each explicitly started Wi-Fi session. Robust bounded form parser handles ordinary Chromium headers and opaque origins with mandatory session code and phone confirmation. Error pages have actionable messages. Application theme uses blue/neutral/amber/lavender/coral, no green theme accents. External map/video imagery is not recolored.

## 3.7.2
Camera playback uses VideoLAN LibVLC 3.6.5 (ARM64/ARMv7 APK). It tries TCP and UDP with hardware and software decoding, bounds startup attempts, starts automatic return only when playback and video output are reported, and supports a draft URL video test and audio mute. Camera credentials remain in the Android Keystore vault and are not included in app error messages. Physical camera validation is required. LibVLC is provided by VideoLAN under its applicable LGPL license; see https://code.videolan.org/videolan/libvlcjni and https://www.videolan.org/legal.html for source and license information.

## 3.7.3
Defaults for new installs: São Paulo and Moscow, Monday–Friday 08:00–17:00, balanced columns. Explicit saved preferences are preserved. Camera buffering notifications no longer obscure already playing video. Layout editing uses a page-specific two-column schematic preview; shared modules retain a shared placement. Web preview is illustrative, not an exact device screenshot.

## 3.7.4
Four directly selectable panels: main, productivity, network, news/football. News and football default enabled on fresh installs; RSS defaults to Agência Brasil, football still requires a token. Existing explicit choices remain respected. Radar fixed to metropolitan São Paulo: map zoom 10 and regional zoom 8, native radar limited to 7 and overlaid at matching geographic coordinates; magnification does not add radar detail. Scrollbars show below-screen content. Browser preview distinguishes real visible layout and inactive modules, includes header and state-specific examples.

## 3.8
Corinthians is fixed; no token or login. ESPN website JSON endpoints are unofficial and may fail/change; scores and standings are unavailable rather than fabricated. G1 SP, G1 Mundo and ge default RSS feeds, round-robin sources with Corinthians headlines prioritized within each. Existing explicit feed overrides retained.

Camera update: optional secondary URL, separate draft stream tests, single optional live mini in main dashboard, manually selected two-stream mosaic, mute, pinch zoom, JPEG through Android document picker and experimental ONVIF RelativeMove for explicitly configured same-camera private IPv4 endpoint and profile. HTTP permitted for LAN ONVIF only by app policy; WS-Security PasswordDigest uses RTSP credentials. No hardware verification. Miniature disabled by default; stops when not visible, in dialogs, mosaic or full-screen. Compact modes try hardware only to limit load. Existing debug signing remains until owner key is configured.

## 3.8.1
Restore the 3.7.4 camera editor: name, single RTSP URL, video test, save/delete. Remove secondary stream selection and ONVIF/PTZ implementation and controls. Existing encrypted camera entries remain readable; additional legacy fields are ignored and dropped on next save. Retain LibVLC, audio, snapshot, zoom, optional mini preview and optional two-camera mosaic, each using its own single URL. No change to camera device configuration. Physical testing pending.

## 3.8.2
Optional dashboards hidden independently; main retained for access. No network polling when network panel hidden. Local radar initially centered on Pirituba, wider Greater São Paulo option, landscape map. News filter defaults on using normalized headline keywords (not infallible). Corinthians calendar via team ID 874 and league fallback; ge headlines remain available independently. Four-digit temporary PIN with five attempts per 10-minute session, separate random 128-bit form token and on-device approval. HTTP trusted LAN only. Camera registration unchanged.

## 3.9
Weekly agenda and local occurrence skips (read-only calendar); task board with browser CRUD, priority and due date; persistent foreground Wi-Fi server on port 8765 after password setup, PBKDF2 salted password, 12-hour cookie session, CSRF token and rate limit, HTTP trusted private LAN only. No cloud/Windows agent. General settings still require confirmation on phone. Weekend module allowlist and idle low-brightness clock. Radar plays sampled historical observations, not future forecasts. Additional forecast warnings use Open-Meteo hourly gusts, temperature and weather codes, not official INMET warnings. Camera implementation unchanged. Physical tests pending.


### 3.9.6

- Alertas com card central responsivo, ícones vetoriais e ações personalizadas.
- Categoria do lembrete configurável no celular e na interface web; lembretes anteriores mantêm categoria Geral.
- Textos longos com rolagem interna; animação de entrada respeita a preferência existente.
- Assinatura permanente obrigatória e dados anteriores preservados nas atualizações compatíveis.


### 3.9.7
- Radar consulta metadados sem cache ao abrir ou atualizar manualmente; mantém cache dos tiles por URL.
- Última imagem por timestamp; animação de até 30 minutos relativos à imagem mais recente, até quatro quadros, começando pelo último.
- Horário, idade e aviso de fonte atrasada; falha de consulta distingue mapa anterior.
- Sem polling automático enquanto aberto.


### 3.9.8
- Radar atual continua RainViewer. Previsão +1h consulta LibreWXR e utiliza exclusivamente quadros futuros de radar.nowcast (até seis, com horário e horizonte exibidos).
- Sem polling. Se a previsão falhar ou não houver horários futuros, mostra indisponibilidade, nunca substitui por histórico. Fontes e caráter experimental identificados na tela.
- LibreWXR público: uso pessoal, melhor esforço, sem SLA. Dados via LibreWXR / NOAA RRQPE / ECMWF IFS / WRF-SMN, conforme região e disponibilidade. https://librewxr.net/terms.html
- Testes unitários e teste de conectividade de catálogo e tile PNG na região de Pirituba pelo CI. Falha externa não impede build; observar resultado antes de afirmar disponibilidade.


### 3.10.0 (passo 1)
- Agenda ignora ocorrências canceladas (STATUS_CANCELED) e reuniões recusadas pelo usuário (ATTENDEE_STATUS_DECLINED). O calendário original continua somente leitura.
- Clima sem permissão de localização usa Pirituba (-23.4809, -46.7261) como padrão, igual ao radar.
- Catálogo do radar (RainViewer e LibreWXR) consultado com parâmetro anti-cache.
- Atualizador aceita APK de até 200 MB (o APK com LibVLC tem cerca de 95 MB).
- CI compila qualquer branch `deskdock-*`; o artefato leva o nome da branch.
- Sem validação física. Build e assinatura dependem do GitHub Actions.


### 3.11.0 (visual)
- Painel principal em três colunas: relógio, relógios mundiais e expediente · reunião em destaque e agenda do dia · clima de Pirituba, previsão e dólar.
- Cabeçalho compacto com abas dos painéis, bateria e botões com ícones vetoriais (câmera, status, ajustes, resumo).
- Ícones de clima vetoriais no lugar de caracteres Unicode; cartões com borda fina, rótulos discretos e barras de progresso próprias.
- Reunião em andamento: título, tempo restante, barra de progresso e próximo compromisso. Próxima reunião em âmbar quando faltam 15 minutos ou menos.
- Agenda do dia com compromissos passados esmaecidos; toque longo ignora a ocorrência só no DeskDock.
- Migração única (`layout_311`): aplica a nova ordem e as colunas padrão; tamanhos de texto e demais preferências são mantidos.
- Pendente: a prévia da web ainda mostra duas colunas; não há validação no aparelho.


### 3.12.0
- Acesso pelo PC em serviço de primeiro plano (`LocalServerService`, tipo specialUse) com notificação fixa e WifiLock: continua ativo com a tela apagada ou o app em segundo plano; reinicia no boot e após atualização quando há senha cadastrada.
- Sessões do navegador persistidas (`deskdock_web_sessions`, só o hash do cookie): o login de 12 h sobrevive a reinícios do app e do servidor. Trocar ou desativar a senha encerra todas as sessões.
- Configurações gerais vindas do PC continuam exigindo aprovação com a tela do DeskDock aberta; tarefas, lembretes e hidratação não.
- Painel principal: dólar no cabeçalho, coluna do clima compactada (nascer/pôr do sol na linha de status), previsão mais densa, agenda mostra os próximos dias quando não há reuniões, tela usa a área do entalhe sem faixa preta.
- Prévia do navegador em três colunas, com o dólar no cabeçalho do painel principal.
- No MIUI: economia de bateria do DeskDock em "Sem restrições" e inicialização automática ativa. Sem validação física.


### 3.13.0
- APK somente arm64-v8a (Poco F1 é 64 bits): cerca de metade do tamanho.
- CI publica automaticamente um GitHub Release `vX.Y.Z` com `DeskDock-X.Y.Z.apk` quando a versão ainda não tem release. O atualizador do app (pacote, versão e assinatura verificados) instala por cima, mantendo os dados.
- Verificação automática de atualização ao abrir o app, no máximo a cada 12 h; só mostra aviso se houver versão nova.


### 3.13.1
- Atualizador: no Android 9/10 a leitura da assinatura do APK baixado (`GET_SIGNING_CERTIFICATES`) pode vir vazia; agora usa a assinatura v1 presente no APK como alternativa, sem afrouxar a exigência de assinatura idêntica.
- A mensagem de falha da atualização informa a etapa exata (download, leitura, pacote, versão ou assinatura).


### 3.14.0
- Notícias com fonte, horário relativo e link: tocar na manchete abre no navegador (somente https); toque longo no cartão abre as fontes RSS.
- Filtro de notícias com contexto: termos policiais e violentos sempre bloqueiam; termos ambíguos no futebol (morte, guerra, execução) só bloqueiam fora de contexto esportivo ou de fonte esportiva.
- Corinthians em Brasileirão, Copa do Brasil, Libertadores, Sul-Americana e Paulistão (ESPN, sem token), com competição em cada jogo, próximos jogos (casa/fora) e classificação do Brasileirão. Perto do jogo ou ao vivo, só o placar do dia da competição é consultado a cada minuto.
- Placar ao vivo do Corinthians no cabeçalho de qualquer painel (toque leva a Notícias e futebol).


### 3.15.0
- Painéis Produtividade e Rede no visual novo: relógio menor fora do Principal; tarefas com prioridade e prazo (hoje, vencida); semana em barras por dia; relógios internacionais com diferença de fuso; lembretes com cor por categoria; hidratação e temporizador redesenhados; conectividade com latência em destaque e barras de sinal Wi-Fi.
- Radar: barra compacta com seletores segmentados (Pirituba / Grande SP, Radar atual / Previsão +1h), ícones de atualizar e fechar e indicador de quadros da previsão. Lógica de consulta inalterada.
- Câmera em tela cheia: botões em pílulas translúcidas e mensagem de status em cartão centralizado. Reprodução inalterada.


### 3.16.0
- Ajustes em tela cheia no visual do painel: categorias em cartões com descrição; formulários com chaves (liga/desliga), botões − / + (toque longo avança 5 passos) e seletores segmentados; botão Salvar em destaque. Demais diálogos (câmeras, lembretes, tarefas, senha) usam o tema escuro com borda fina.
- Backup completo (`DeskDock-backup`, schema 1): configurações, layout, relógios, fontes RSS, tarefas, lembretes, reuniões ignoradas e hidratação. Não inclui câmeras, senha web, sessões, histórico de energia nem de falhas.
- Pelo PC: página Backup no navegador para baixar e restaurar; a restauração exige aprovação no celular. No app: Ajustes → Backup e atualização. Arquivos antigos só de configurações (`DeskDock-settings`) continuam aceitos.
- Na restauração, lembretes únicos já vencidos ficam encerrados e recorrentes vão para a próxima ocorrência, para não disparar alertas antigos de uma vez.


### 3.17.0
- Chuva na próxima hora: a cada 15 min, enquanto o painel está aberto, lê o nowcast LibreWXR num raio de ~2 km do ponto do painel (Pirituba ou localização do Android). Mostra "Chuva em ~X min" no cartão do clima e notifica uma vez por episódio. Experimental, intensidade aproximada pela cor, não é alerta oficial.
- Resumo de fim de expediente (até 2 h após o fim, em dia útil): agenda de amanhã, tarefas pendentes, lembretes de amanhã e clima de amanhã. O botão Resumo mostra o resumo da manhã ou da tarde conforme o horário.
- Notificações do Corinthians: início do jogo, gols (placar atualizado a cada minuto durante o jogo) e fim de jogo.
- Modo reunião: durante reunião em andamento, notificações de chuva e futebol chegam sem som, o resumo da tarde espera a reunião acabar e o lembrete de hidratação continua pausado.
- Novas opções: "Aviso de chuva na próxima hora", "Resumo no fim do expediente" e "Notificações do Corinthians" (app e navegador).
