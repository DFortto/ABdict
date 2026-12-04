# Privacy Policy — ABdict

**Effective Date / Last Updated:** December 4, 2026  
**Application:** ABdict (`io.github.dfortto.abdict`)  
**Developer:** DFortto  
**Source Code Repository:** https://github.com/DFortto/ABdict  

---

## English

### 1. Overview
**ABdict** (`io.github.dfortto.abdict`), developed by **DFortto**, is an open-source, ad-free, 100% offline dictionary application for Android distributed under the GNU General Public License v3.0 (GPLv3). Your privacy is fundamental: **ABdict does not collect, store on external servers, transmit, sell, or share any personal or sensitive user data.**

### 2. Data Collection and Usage
- **No Personal Data Collected:** ABdict does not require user registration, accounts, names, email addresses, phone numbers, location data, contacts, identifiers, or payment details.
- **No Analytics, Telemetry, or Crash Trackers:** ABdict contains zero third-party analytics SDKs, advertising SDKs, profiling tools, or telemetry services.
- **No Internet Access:** ABdict does not request the `android.permission.INTERNET` or `android.permission.ACCESS_NETWORK_STATE` permissions and cannot transmit any data over the network.

### 3. Local On-Device Data Processing
All functionality operates exclusively locally on your Android device:
- **Lookups & Text Selection (`ACTION_PROCESS_TEXT`):** Words searched directly inside ABdict or selected via Android's text-selection menu ("Define in ABdict") are queried solely against the local on-device SQLite FTS5 database and are never sent outside your device.
- **Saved Words & Preferences:** Bookmarked words ("Saved Words") and interface preferences (such as pop-up card opacity) are stored strictly in the app's private internal storage on your device (`Context.MODE_PRIVATE` / Room database). You can delete saved words at any time within the app or clear all app data via Android system settings (or by uninstalling the app).
- **Imported Dictionary Files:** When you import dictionary files (`.bgl`, `.ld2`, `.ifo`, `.dict.dz`, `.tar.bz2`, `.tbz2`, `.tsv`), ABdict reads only the specific file you explicitly choose through Android's system file picker (Storage Access Framework) without requesting broad storage permissions (`READ_EXTERNAL_STORAGE` or `MANAGE_EXTERNAL_STORAGE`).

### 4. Data Sharing with Third Parties
Because ABdict collects **zero** user or device data, **no data is shared with any third parties** under any circumstances.

### 5. Children's Privacy
ABdict does not collect personal information from anyone, including children under the age of 13.

### 6. Security & Open-Source Transparency
ABdict's complete source code is publicly auditable at https://github.com/DFortto/ABdict under the GNU GPLv3 license, allowing anyone to verify that no hidden data collection or network transmission exists.

### 7. Changes to This Privacy Policy
If future versions of ABdict introduce any change affecting how data is handled, this Privacy Policy will be updated on this page prior to release with a revised "Last Updated" date.

### 8. Contact
If you have any questions regarding this Privacy Policy or ABdict's privacy practices, please open an issue or contact the developer **DFortto** via the official repository:  
https://github.com/DFortto/ABdict/issues

---

## Português (Brasil)

### 1. Visão Geral
O **ABdict** (`io.github.dfortto.abdict`), desenvolvido por **DFortto**, é um aplicativo de dicionário para Android de código aberto (GNU GPLv3), gratuito, sem anúncios e **100% offline**. Sua privacidade é absoluta: **o ABdict não coleta, não armazena em servidores externos, não transmite, não vende e não compartilha nenhum dado pessoal ou sensível do usuário ou do dispositivo.**

### 2. Coleta e Uso de Dados
- **Zero Coleta de Dados Pessoais:** O ABdict não solicita cadastro, login, nome, e-mail, telefone, localização, contatos, identificadores de publicidade nem dados financeiros.
- **Sem Rastreadores, Anúncios ou Telemetria:** O aplicativo não incorpora nenhum SDK de anúncios, análise de uso (*analytics*) ou rastreamento de terceiros.
- **Sem Acesso à Internet:** O ABdict não declara as permissões `android.permission.INTERNET` nem `android.permission.ACCESS_NETWORK_STATE`, sendo tecnicamente incapaz de enviar informações pela rede.

### 3. Processamento Exclusivamente Local no Dispositivo
Todos os recursos funcionam integralmente dentro do próprio aparelho do usuário:
- **Consultas e Seleção de Texto (`ACTION_PROCESS_TEXT`):** Palavras pesquisadas no app ou enviadas pelo menu de seleção de texto do Android ("Definir no ABdict") são consultadas apenas no banco de dados local SQLite FTS5 do próprio dispositivo.
- **Palavras Salvas e Preferências:** Os favoritos ("Palavras Salvas") e ajustes visuais (como opacidade do pop-up) ficam gravados unicamente no armazenamento interno privado do aplicativo no seu aparelho, podendo ser apagados a qualquer momento pelo usuário dentro do app, nas configurações do Android ou ao desinstalar o aplicativo.
- **Importação de Dicionários:** Ao importar arquivos de dicionário (`.bgl`, `.ld2`, `.ifo`, `.dict.dz`, `.tar.bz2`, `.tbz2`, `.tsv`), o ABdict lê apenas o arquivo selecionado explicitamente por você através do seletor nativo do Android (*Storage Access Framework*), sem solicitar acesso amplo aos seus arquivos pessoais.

### 4. Compartilhamento de Dados com Terceiros
Como **nenhum dado** do usuário ou do dispositivo é coletado, **nenhuma informação é compartilhada com terceiros**.

### 5. Privacidade Infantil
O ABdict não coleta dados pessoais de nenhum usuário, incluindo menores de 13 anos.

### 6. Transparência e Código Aberto
Todo o código-fonte do ABdict é público e auditável em https://github.com/DFortto/ABdict sob licença GNU GPLv3.

### 7. Alterações nesta Política de Privacidade
Caso versões futuras alterem qualquer aspecto técnico relacionado à privacidade, esta página será atualizada com a nova data de revisão antes da disponibilização da atualização.

### 8. Contato
Em caso de dúvidas sobre esta Política de Privacidade, entre em contato com o desenvolvedor **DFortto** pelo canal oficial do projeto:  
https://github.com/DFortto/ABdict/issues
