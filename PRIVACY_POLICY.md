# Privacy Policy — ABdict

**Effective Date / Last Updated:** December 21, 2026  
**Application:** ABdict (`io.github.dfortto.abdict`)  
**Developer:** DFortto  
**Source Code Repository:** https://github.com/DFortto/ABdict  

---

## English

### 1. Overview
**ABdict** (`io.github.dfortto.abdict`), developed by **DFortto**, is an open-source, ad-free, offline-first dictionary application for Android distributed under the GNU General Public License v3.0 (GPLv3). Your privacy is fundamental: **ABdict does not collect, store on external servers, transmit, sell, or share any personal or sensitive user or device data.**

### 2. Data Collection and Usage
- **No Personal Data Collected:** ABdict does not require user registration, accounts, names, email addresses, phone numbers, location data, contacts, photos, microphone, camera, advertising IDs, or payment details.
- **No Analytics, Telemetry, or Crash Trackers:** ABdict contains zero third-party analytics SDKs, advertising SDKs, profiling tools, or automated telemetry/crash-reporting services.
- **No Background Network Activity:** ABdict never contacts any server in the background and never sends your search queries, looked-up words, saved words, or dictionary contents over the network.

### 3. On-Demand Network Access (Optional Open Dictionary Catalog)
ABdict declares the `android.permission.INTERNET` permission **exclusively** for user-initiated, on-demand downloads of free, open-source dictionaries when you choose to open the integrated **Open Dictionary Catalog** (either during the optional first-launch onboarding or in the **Dictionaries** tab):
- **Public Open-Source Dictionary Hosts:** When you open the catalog or download a dictionary, ABdict connects directly over HTTPS solely to public open-source repositories:
  - **Wiktionary StarDict** via the official KOReader dictionary index and Hugging Face (`raw.githubusercontent.com/koreader/koreader` and `huggingface.co/buckets/xxyzz/wiktionary_stardict`, CC BY-SA 4.0)
  - **reader.dict** (`reader-dict.com`, Wiktionary-based monolingual StarDict archives)
  - **FreeDict** (`freedict.org/freedict-database.json` and FreeDict StarDict release archives)
- **Zero User Data Sent:** ABdict sends only standard read-only HTTPS GET requests for public catalog files and dictionary archives. It never transmits user identifiers, search history, favorites, or personal data. As with any standard web request, the third-party file hosts may receive routine technical connection metadata (such as your IP address and HTTP headers) under their own privacy policies.
- **100% Optional:** If you skip the catalog and use the built-in **Open English WordNet 2025** dictionary or import local files, ABdict makes **zero** network requests.

### 4. Local On-Device Data Processing & Storage
All dictionary features operate exclusively locally on your Android device:
- **Lookups & Text Selection (`ACTION_PROCESS_TEXT`):** Words searched directly inside ABdict or selected via Android's text-selection menu ("Define in ABdict") are queried solely against the local on-device SQLite FTS5 database and are never sent outside your device.
- **Audio Pronunciation (Text-to-Speech):** Spoken word pronunciation uses Android's built-in local Text-to-Speech engine without requiring any extra permissions.
- **Saved Words, Highlight Colors & CSV Export:** Bookmarked words ("Saved Words"), highlighter colors, dictionary priority order, enabled/disabled dictionary switches, and UI preferences (such as pop-up card opacity) are stored strictly in the app's private internal storage on your device (`Context.MODE_PRIVATE` / Room database). Exporting Saved Words to a 2-column `.csv` spreadsheet uses Android's native Storage Access Framework (`CreateDocument`) so you choose where to save the file without granting broad storage permissions. You can delete saved words at any time within the app or clear all app data via Android system settings (or by uninstalling the app).
- **Imported Dictionary Files:** When you import dictionary files (`.bgl`, `.ld2`, `.tar.zst`, `.tar.xz`, `.tar.bz2`, `.tbz2`, `.tar.gz`, `.zip`, `.ifo`, `.dict.dz`, `.tsv`, `.tab`, `.tsv.gz`), ABdict reads only the specific file you explicitly choose through Android's system file picker (Storage Access Framework) without requesting broad storage permissions (`READ_EXTERNAL_STORAGE` or `MANAGE_EXTERNAL_STORAGE`).
- **Optional User-Initiated Bug Reports:** If you choose **Report a Bug / Feedback**, ABdict opens your web browser (GitHub Issues) or email app with a pre-filled template containing only non-personal technical metadata (app version, Android version, device model, app language, and dictionary count) that you can inspect, edit, or cancel before sending.

### 5. Data Sharing with Third Parties
Because ABdict collects **zero** user or device data, **no personal or sensitive data is shared with any third parties** under any circumstances.

### 6. Children's Privacy
ABdict does not collect personal information from anyone, including children under the age of 13.

### 7. Security & Open-Source Transparency
ABdict's complete source code is publicly auditable at https://github.com/DFortto/ABdict under the GNU GPLv3 license, allowing anyone to verify that network access is strictly limited to user-initiated open-source dictionary downloads and that no hidden data collection exists.

### 8. Changes to This Privacy Policy
If future versions of ABdict introduce any change affecting how data is handled, this Privacy Policy will be updated on this page prior to release with a revised "Last Updated" date.

### 9. Contact
If you have any questions regarding this Privacy Policy or ABdict's privacy practices, please open an issue or contact the developer **DFortto** via the official repository:  
https://github.com/DFortto/ABdict/issues

---

## Português (Brasil)

### 1. Visão Geral
O **ABdict** (`io.github.dfortto.abdict`), desenvolvido por **DFortto**, é um aplicativo de dicionário para Android de código aberto (GNU GPLv3), gratuito, sem anúncios e **focado em uso offline**. Sua privacidade é absoluta: **o ABdict não coleta, não armazena em servidores externos, não transmite, não vende e não compartilha nenhum dado pessoal ou sensível do usuário ou do dispositivo.**

### 2. Coleta e Uso de Dados
- **Zero Coleta de Dados Pessoais:** O ABdict não solicita cadastro, login, nome, e-mail, telefone, localização, contatos, fotos, câmera, microfone, identificadores de publicidade nem dados financeiros.
- **Sem Rastreadores, Anúncios ou Telemetria:** O aplicativo não incorpora nenhum SDK de anúncios, análise de uso (*analytics*) ou envio automático de relatórios de falha.
- **Sem Tráfego em Segundo Plano:** O ABdict nunca se conecta a servidores em segundo plano e nunca envia suas pesquisas, palavras consultadas, favoritos ou arquivos pessoais pela rede.

### 3. Acesso à Internet Sob Demanda (Catálogo Opcional de Dicionários Abertos)
O ABdict declara a permissão `android.permission.INTERNET` **exclusivamente** para baixar, somente quando o usuário solicitar, dicionários gratuitos e de código aberto através do **Catálogo de Dicionários Abertos** integrado (no tutorial opcional da primeira abertura ou na aba **Dicionários**):
- **Repositórios Públicos Open-Source:** Ao abrir o catálogo ou baixar um dicionário, o ABdict conecta-se via HTTPS apenas a fontes públicas de código aberto:
  - **Wiktionary StarDict** via índice oficial do KOReader e Hugging Face (`raw.githubusercontent.com/koreader/koreader` e `huggingface.co/buckets/xxyzz/wiktionary_stardict`, CC BY-SA 4.0)
  - **reader.dict** (`reader-dict.com`, dicionários monolíngues StarDict baseados no Wiktionary)
  - **FreeDict** (`freedict.org/freedict-database.json` e pacotes StarDict oficiais do FreeDict)
- **Nenhum Dado do Usuário Enviado:** O ABdict faz apenas requisições HTTPS GET somente leitura para obter a lista pública do catálogo e os arquivos de dicionário escolhidos. Nenhum identificador do usuário, histórico de buscas ou palavra salva é transmitido. Como em qualquer acesso padrão à web, os servidores de hospedagem desses arquivos públicos podem receber metadados técnicos rotineiros de conexão (como endereço IP e cabeçalhos HTTP), regidos pelas respectivas políticas de privacidade de cada projeto.
- **100% Opcional:** Se você não abrir o catálogo e usar apenas o dicionário integrado **Open English WordNet 2025** ou arquivos importados localmente, o ABdict realiza **zero** acessos à rede.

### 4. Processamento e Armazenamento Exclusivamente Locais
Todos os recursos de dicionário funcionam integralmente dentro do próprio aparelho do usuário:
- **Consultas e Seleção de Texto (`ACTION_PROCESS_TEXT`):** Palavras pesquisadas no app ou enviadas pelo menu de seleção de texto do Android ("Definir no ABdict") são consultadas apenas no banco de dados local SQLite FTS5 do próprio dispositivo.
- **Pronúncia em Áudio (TTS):** A pronúncia falada utiliza o motor nativo de conversão de texto em fala (*Text-to-Speech*) do próprio Android, sem permissões adicionais.
- **Palavras Salvas, Destaques de Cor e Exportação CSV:** Os favoritos ("Palavras Salvas"), cores de destaque marca-texto, ordem personalizada dos dicionários, ativação/desativação individual e ajustes visuais (como opacidade do pop-up) ficam gravados unicamente no armazenamento interno privado do aplicativo no seu aparelho. A exportação das palavras salvas para planilha `.csv` de 2 colunas utiliza o seletor nativo do Android (*Storage Access Framework*), sem exigir permissões amplas de armazenamento. Você pode apagar seus dados a qualquer momento dentro do app, nas configurações do Android ou ao desinstalar o aplicativo.
- **Importação de Dicionários Locais:** Ao importar arquivos de dicionário (`.bgl`, `.ld2`, `.tar.zst`, `.tar.xz`, `.tar.bz2`, `.tbz2`, `.tar.gz`, `.zip`, `.ifo`, `.dict.dz`, `.tsv`, `.tab`, `.tsv.gz`), o ABdict lê apenas o arquivo selecionado explicitamente por você através do seletor nativo do Android (*Storage Access Framework*), sem solicitar acesso amplo aos seus arquivos pessoais.
- **Relato de Bugs Opcional:** Caso você toque em **Reportar Erro / Feedback**, o ABdict apenas abre o navegador (GitHub Issues) ou seu cliente de e-mail com um modelo pré-preenchido contendo somente dados técnicos não pessoais (versão do app, versão do Android, modelo do aparelho, idioma do app e quantidade de dicionários), que você pode revisar, editar ou cancelar antes de enviar.

### 5. Compartilhamento de Dados com Terceiros
Como **nenhum dado pessoal ou sensível** do usuário ou do dispositivo é coletado, **nenhuma informação é compartilhada com terceiros**.

### 6. Privacidade Infantil
O ABdict não coleta dados pessoais de nenhum usuário, incluindo menores de 13 anos.

### 7. Transparência e Código Aberto
Todo o código-fonte do ABdict é público e auditável em https://github.com/DFortto/ABdict sob licença GNU GPLv3, permitindo verificar que o acesso à rede limita-se estritamente ao download opcional de dicionários abertos iniciado pelo usuário.

### 8. Alterações nesta Política de Privacidade
Caso versões futuras alterem qualquer aspecto técnico relacionado à privacidade, esta página será atualizada com a nova data de revisão antes da disponibilização da atualização.

### 9. Contato
Em caso de dúvidas sobre esta Política de Privacidade, entre em contato com o desenvolvedor **DFortto** pelo canal oficial do projeto:  
https://github.com/DFortto/ABdict/issues
