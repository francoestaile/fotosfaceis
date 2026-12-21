# Fotos Fáceis

App Android (pt-BR) para gravar vídeos com filtro ao vivo, escolher os melhores quadros como fotos e exportar vídeos com filtro — tudo localmente no aparelho, sem FFmpeg, sem nuvem, sem APIs pagas e sem bibliotecas de ícones (só emoji).

Pacote: `com.francoestaile.fotosfaceis` · minSdk 26 · targetSdk 37 · Kotlin + Jetpack Compose + CameraX + Media3.

## Funcionalidades

- **📷 Câmera**: gravação com preview filtrado ao vivo (presets, LUTs `.cube`, sliders), gravação de vídeo "limpo" sem filtro, timer, duração máxima, resolução 1080p/4K, 30/60 fps, espelho para selfie.
- **🎞️ Vídeos**: biblioteca local com miniaturas, detalhes do vídeo e ações:
  - 🗑️ **Apagar** (remove entrada, arquivo e miniatura);
  - 🖼️ **Extrair fotos** → triagem;
  - 📤 **Exportar vídeo com filtro** → escolha de preset/LUT/sliders e exportação em H.264 mantendo o áudio original.
- **🖼️ Extrair fotos (triagem)**:
  - análise sequencial com `MediaExtractor` + `MediaCodec` (sem `getFrameAtTime` em laço), escolha do quadro mais nítido por janela (~0,75 s, variância do laplaciano), até ~120 candidatos, vídeos curtos/baixa qualidade relaxam o corte;
  - cartões com arrastar: direita = selecionar, esquerda = descartar, segurar = ver o quadro original sem filtro; desfazer;
  - ajuste fino de −0,5 s a +0,5 s quadro a quadro;
  - 💾 exportar selecionadas em resolução máxima (JPEG ~95) para `Pictures/Fotos Fáceis` via MediaStore, com progresso, cancelamento e retentativa em resolução menor se faltar memória.
- **🎞️ Importar vídeos da galeria**: pelo botão "Importar da galeria" em Vídeos, em Escolher, ou compartilhando vídeos de outros apps (TikTok, WhatsApp, Instagram, câmera nativa) via `ACTION_SEND` / `ACTION_SEND_MULTIPLE`. A cópia é feita em streaming para a pasta privada do app como `IMPORT_yyyyMMdd_HHmmss.<ext>` com progresso, cancelamento e verificação de espaço; o arquivo original na galeria nunca é alterado. Formatos sem decodificador no aparelho, arquivos corrompidos ou sem faixa de vídeo mostram mensagem amigável e não entram na biblioteca. Vídeos HDR/10 bits são aceitos com aviso de cor.
- **⚙️ Ajustes**: resolução, fps, qualidade, espelho, timer, duração máxima, feedback do timer, opção "Apagar a cópia importada depois de exportar as fotos" (padrão desligado; o original da galeria nunca é apagado), diagnóstico e créditos.

## Compilação

Requisitos: JDK 17 e Android SDK (compileSdk 37, build-tools 37.0.0). Configure `local.properties` com `sdk.dir=...`.

```powershell
.\gradlew.bat assembleDebug testDebugUnitTest lintDebug
```

APK de debug gerado em `app\build\outputs\apk\debug\app-debug.apk`.

## Filtros `.cube` e créditos

**Filtros `.cube` por Presetpro (código aberto).**

Os arquivos `.cube` de terceiros **não são redistribuídos neste repositório** (estão no `.gitignore`, em `app/src/main/assets/luts/*.cube`). Sem eles o app funciona normalmente com os 7 presets internos e com LUTs `.cube` importadas pelo usuário. Para habilitar as LUTs embutidas localmente, coloque os arquivos licenciados em `app/src/main/assets/luts/` com os nomes esperados pelo catálogo (`presetpro_color_film.cube`, `presetpro_filmmaker.cube`, `presetpro_film_style.cube`, `presetpro_fuji_portrait.cube`, `presetpro_gold_200.cube`, `presetpro_nomad.cube`).

## Responsabilidade de uso

Use apenas vídeos próprios ou com permissão dos autores. **Você é responsável pelos vídeos que importar e pelo uso das fotos e vídeos gerados.** O app não remove marcas d'água e não envia nada para a internet: todo o processamento e armazenamento acontece no aparelho.
