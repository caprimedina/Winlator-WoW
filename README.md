<p align="center">
  <img src="docs/banner.svg" alt="Winlator WoW" width="100%" />
</p>

<p align="center">
  <a href="https://github.com/caprimedina/Winlator-WoW/releases"><img src="https://img.shields.io/badge/release-v11.3.0--wow.2-E8BF62?style=for-the-badge" alt="Release" /></a>
  <img src="https://img.shields.io/badge/Base-Winlator%2011.3-1E160B?style=for-the-badge&labelColor=C79E47" alt="Base Winlator 11.3" />
  <a href="https://github.com/caprimedina/CaprimedinaUI"><img src="https://img.shields.io/badge/Addon-CaprimedinaUI-2A1F0F?style=for-the-badge&labelColor=C79E47" alt="CaprimedinaUI" /></a>
  <a href="LICENSE"><img src="https://img.shields.io/badge/Licencia-MIT-3B2F1D?style=for-the-badge" alt="Licencia MIT" /></a>
</p>

<p align="center">
  <strong>Bifurcación (fork) optimizada de <a href="https://github.com/brunodev85/winlator">Winlator 11.3 (brunodev85)</a></strong><br/>
  Diseñada para ofrecer una experiencia nativa en Android al jugar <strong>World of Warcraft 3.3.5a</strong> junto al addon <a href="https://github.com/caprimedina/CaprimedinaUI"><strong>CaprimedinaUI</strong></a>.
</p>

---

## ℹ️ Sobre esta bifurcación

Este proyecto parte del código oficial de [**brunodev85/winlator**](https://github.com/brunodev85/winlator.git) (`11.3`) y mantiene total crédito y agradecimiento a su autor original.

El objetivo de **Winlator WoW** es optimizar la experiencia táctil, el launcher y la integración directa con **World of Warcraft 3.3.5a** y [**CaprimedinaUI**](https://github.com/caprimedina/CaprimedinaUI) — sin perder la compatibilidad con el modo clásico de Winlator para cualquier otro juego de Windows.

---

## ✨ Mejoras principales incluidas

| Área | Mejora |
| --- | --- |
| **Launcher nativo oscuro/dorado** | Interfaz inspirada en un launcher de juego nativo con escáner automático de carpetas, creación automática de contenedores/accesos directos y extracción real del ícono `.exe`. |
| **Instalador y descargador de WoW 3.3.5** | Permite descargar WoW 3.3.5 (`.zip` con auto-extracción o `.rar` con ZArchiver) o instalar un `.zip` local directamente en `Downloads/Games/<nombre>` mostrando progreso real (`%`, archivos y `GB`). |
| **Ajustes completos nativos** | Pantalla **Ajustes del Juego y Contenedor** con 4 pestañas (*Gráficos y Pantalla*, *Rendimiento y Audio*, *Sistema y Env*, *Controles y App*), incluyendo controladores Vulkan/OpenGL, DX Wrapper, Box64 y descarga de versiones. |
| **Resolución nativa y `Config.wtf` automático** | Al crear o iniciar un contenedor WoW escribe automáticamente `Config.wtf` (`gxResolution`, `gxWindow`, `gxMaximize`, `movie "0"`, `playIntroMovie "4"`, etc.) y omite la cinemática inicial para arrancar siempre bien centrado. |
| **Realmlist e Inicio rápido** | Selector rápido de servidores detectados desde el Lua de inicio dentro de `Interface/` y gestor multi-cuenta de **Inicio rápido** (se oculta automáticamente si el cliente no incluye el archivo). |
| **Gestor de AddOns con auto-actualizador** | Habilita/deshabilita AddOns, instala desde `.zip`, elimina con confirmación y detecta/descarga/actualiza automáticamente [**CaprimedinaUI + CaprimedinaUI_Data**](https://github.com/caprimedina/CaprimedinaUI) desde GitHub Releases (**100% recomendado**, destacado en verde). |
| **Puente RGB v2 para CaprimedinaUI** | Sincroniza en tiempo real (`14` celdas) el joystick virtual, salto y los botones compactos de **Andar / Auto-correr / Sentar** (`KEY_INSERT` para AutoRun). Lectura optimizada con throttle adaptativo (`450ms` con puente activo, `1200ms` en espera) y caché de estado para evitar congelamientos de pantalla en zonas con mucha gente (Orgrimmar/ciudades). |
| **Estabilidad gráfica en Adreno 730/740** | Turnip ya no fuerza `TU_DEBUG=sysmem` en Adreno 730/740 y usa **FIFO** por defecto como modo de presentación, reduciendo tirones y bloqueos de imagen en ciudades. |
| **Estética CaprimedinaUI completa** | Interfaz oscura/dorada CaprimedinaUI aplicada a toda la app (incluido el modo clásico), icono nuevo y firma permanente `caprimedina-debug.jks` para actualizar sin desinstalar. |
| **Táctil y cursor mejorados** | **"Mover el cursor al punto de contacto"** activado por defecto en el primer inicio; doble toque derecho más preciso (`230ms` / `80px`); corrección para que aceptar **Controles de entrada** sin perfil no desactive los botones del puente Java. |
| **Interfaz responsive** | Diálogos, listas y tarjeta principal del launcher con `ScrollView` y ajuste automático (`fitDialogToScreen`) para funcionar igual de bien en pantallas grandes y compactas (ej. Moto Edge 30 Pro y Poco X3 Pro). |
| **Gestión segura de contenedores** | Botón **Eliminar** para quitar un contenedor/juego del launcher **sin borrar los archivos del juego** en el almacenamiento. |

---

## 🆕 Novedades v11.3.0-wow.2

- **Tematización completa CaprimedinaUI** en toda la interfaz de Winlator 11.3, incluido el modo clásico: paleta oscura/dorada, botones, diálogos, drawer, toolbar, ajustes y pantallas de controles.
- **Icono CaprimedinaUI** en todas las densidades (adaptativo, round y monocromo).
- **Menos bloqueos en ciudades (Orgrimmar):**
  - El puente RGB ya no ejecuta `glReadPixels` cada `220ms`; ahora usa `450ms` con el puente activo y `1200ms` cuando no se detecta, evitando stalls síncronos de GPU.
  - Turnip deja de forzar `TU_DEBUG=sysmem` en Adreno 730/740 y el modo de presentación por defecto pasa de `mailbox` a `FIFO`.
- **Firma permanente** (`keystore/caprimedina-debug.jks`, SHA-256 `5231aa61…`) para instalar actualizaciones encima sin desinstalar.

---

## 📸 Capturas de pantalla

| Launcher principal | Juegos detectados e instalador ZIP |
| :---: | :---: |
| ![Launcher inicio](docs/capturas/01_launcher_inicio.jpg) | ![Juegos detectados](docs/capturas/02_juegos_detectados.jpg) |

| Descarga de WoW 3.3.5 | Inicio rápido y Realmlist |
| :---: | :---: |
| ![Descarga WoW](docs/capturas/03_descarga_wow.jpg) | ![Inicio rápido](docs/capturas/04_inicio_rapido_realmlist.jpg) |

| Selector de servidores | Ajustes — Gráficos y Pantalla |
| :---: | :---: |
| ![Selector servidor](docs/capturas/05_selector_servidor.jpg) | ![Ajustes gráficos](docs/capturas/06_ajustes_graficos.jpg) |

| Ajustes — Rendimiento y Audio | Ajustes — Controles y App |
| :---: | :---: |
| ![Ajustes rendimiento](docs/capturas/07_ajustes_rendimiento.jpg) | ![Ajustes controles](docs/capturas/08_ajustes_controles.jpg) |

| AddOns — Instalar CaprimedinaUI | AddOns instalados y al día |
| :---: | :---: |
| ![AddOns instalar](docs/capturas/09_addons_instalar_capri.jpg) | ![AddOns instalados](docs/capturas/10_addons_instalados.jpg) |

| Menú lateral en juego | Controles de entrada (scroll) |
| :---: | :---: |
| ![Menú en juego](docs/capturas/11_menu_en_juego.jpg) | ![Controles entrada](docs/capturas/12_controles_entrada.jpg) |

---

## 📦 Instalación

1. Descarga el APK desde la sección de [**Releases**](https://github.com/caprimedina/Winlator-WoW/releases).
2. Instálalo en tu dispositivo Android (ARM64).
3. Al abrir **Winlator WoW**, pulsa **Buscar juego** (para detectar tu carpeta de WoW o instalar un `.zip` local) o **Descargar WoW 3.3.5**.
4. Una vez creado el juego, abre **AddOns** e instala **CaprimedinaUI + Data (100% recomendado)** con un toque.
5. Pulsa **JUGAR**.

> **Nota sobre compatibilidad con el Winlator original:** los binarios internos de `rootfs.tzst` usan la ruta `/data/data/com.winlator/`, por lo que esta app mantiene `applicationId = "com.winlator"`. Si tienes otro Winlator instalado con el mismo ID de paquete, Android pedirá desinstalar uno antes de instalar el otro.

---

## 🔗 Proyectos relacionados y créditos

- **Addon recomendado:** [caprimedina/CaprimedinaUI](https://github.com/caprimedina/CaprimedinaUI)
- **Proyecto base original:** [brunodev85/winlator](https://github.com/brunodev85/winlator)

---

## 📄 Licencia

Distribuido bajo la licencia [MIT](LICENSE), heredada del proyecto original [Winlator](https://github.com/brunodev85/winlator).
