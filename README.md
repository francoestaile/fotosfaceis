# Fotos Fáceis

App Android (pt-BR) para gravar vídeos com filtro ao vivo, escolher os melhores quadros como fotos e exportar vídeos com filtro — tudo localmente no aparelho, sem FFmpeg, sem nuvem, sem APIs pagas e sem bibliotecas de ícones (só emoji).

Pacote: `com.francoestaile.fotosfaceis` · minSdk 26 · targetSdk 37 · Kotlin + Jetpack Compose + CameraX + Media3.

## Funcionalidades

### 📷 Câmera (Foto e Vídeo ao vivo)
- **Preview filtrado em tempo real:** aplicação ao vivo de presets, LUTs 3D (`.cube`) e ajustes manuais diretamente na tela da câmera.
- **Modo Foto "Super HD":** preset otimizado (**`⚡ Super HD`**) focado em nitidez real, preservação de textura natural da pele e excelente base para edições posteriores.
- **Gravação de vídeo:** opção de gravar com filtro ao vivo ou vídeo "limpo" sem filtro, suporte a **1080p / 4K**, **30 / 60 fps**, timer, duração máxima e espelhamento para selfie.

### 🎨 Cores, LUTs `.cube` e Ajustes Finos
- **Catálogo de LUTs customizadas:** inclui filtros pensados para tons de pele naturais e estéticas cinematográficas/limpas — como **`Pele Latina`**, **`Canela Veludo`** e **`iPhone Natural`** (curva tonal suave, sombras limpas, altas luzes controladas e saturação equilibrada).
- **Importação de `.cube`:** suporte a LUTs 3D customizadas importadas diretamente para o app (`app/src/main/assets/luts/`).
- **Sliders com precisão (`-` / `+`):** controles estáveis sem tremor na porcentagem, com dígitos alinhados e botões dedicados de **`-`** e **`+`** ao lado de cada barra para ajuste fino (exposição, contraste, calor, saturação, intensidade do filtro, etc.).

### 🎞️ Vídeos e Importação
- **Biblioteca local:** miniaturas, detalhes do vídeo e ações rápidas:
  - 🗑️ **Apagar:** remove entrada, arquivo e miniatura;
  - 🖼️ **Extrair fotos → triagem**;
  - 📤 **Exportar vídeo com filtro:** escolha de preset/LUT/sliders e exportação em H.264 mantendo o áudio original.
- **Importar da galeria ou de outros apps:** pelo botão *"Importar da galeria"* em Vídeos, em Escolher, ou compartilhando de outros apps (TikTok, WhatsApp, Instagram, câmera nativa) via `ACTION_SEND` / `ACTION_SEND_MULTIPLE`.
  - Cópia em streaming para a pasta privada do app (`IMPORT_yyyyMMdd_HHmmss.<ext>`) com progresso, cancelamento e verificação de espaço (o original na galeria nunca é alterado).
  - Tratamento amigável para arquivos sem decodificador/corrompidos e aviso de cor para vídeos HDR/10 bits.

### 🖼️ Extrair Fotos (Triagem Inteligente)
- **Seleção automática por nitidez:** análise sequencial com `MediaExtractor` + `MediaCodec` (sem `getFrameAtTime` em laço), escolhendo o quadro mais nítido por janela (~0,75 s, variância do laplaciano), até ~120 candidatos.
- **Cartões com gestos:** arrastar para a direita seleciona, esquerda descarta, segurar exibe o quadro original sem filtro; opção de desfazer.
- **Ajuste fino quadro a quadro:** navegação de `−0,5 s` a `+0,5 s` em volta do frame escolhido.
- **Exportação em alta qualidade:** salva as selecionadas em resolução máxima (`JPEG ~95`) em `Pictures/Fotos Fáceis` via `MediaStore`, com progresso, cancelamento e retentativa em resolução menor se faltar memória.

### ⚙️ Ajustes
- Resolução, FPS, qualidade, espelho, timer, duração máxima e feedback do timer.
- Opção *"Apagar a cópia importada depois de exportar as fotos"* (padrão desligado; o original da galeria nunca é apagado).
- Diagnóstico e créditos.

## Compilação

Requisitos: JDK 17 e Android SDK (compileSdk 37, build-tools 37.0.0). Configure `local.properties` com `sdk.dir=...`.

```powershell
.\gradlew.bat assembleDebug testDebugUnitTest lintDebug
```

APK de debug gerado em `app\build\outputs\apk\debug\app-debug.apk`.

## Filtros `.cube` e créditos

**Filtros `.cube`.**

### 🎨 Presets, LUTs `.cube` e Ajustes Finos
- **Presets e LUTs pré-definidas:** já vem com opções prontas para usar, incluindo filtros pensados para tons de pele naturais e estéticas limpas/cinematográficas — como **`Pele Latina`**, **`Canela Veludo`** e **`iPhone Natural`** (curva tonal suave, sombras limpas, altas luzes controladas e saturação equilibrada).
- **Importação de LUTs `.cube`:** aceita arquivos no formato **`.cube`** — além dos pré-definidos do app, você pode importar facilmente outras LUTs de sua preferência encontradas na internet para personalizar ainda mais o visual das suas fotos e vídeos.
- **Sliders com precisão (`-` / `+`):** controles estáveis sem tremor na porcentagem, com dígitos alinhados e botões dedicados de **`-`** e **`+`** ao lado de cada barra para ajuste fino (exposição, contraste, calor, saturação, intensidade do filtro, etc.).
## Responsabilidade de uso

Use apenas vídeos próprios ou com permissão dos autores. **Você é responsável pelos vídeos que importar e pelo uso das fotos e vídeos gerados.** O app não remove marcas d'água e não envia nada para a internet: todo o processamento e armazenamento acontece no aparelho.
