# App standards

Rules every screen of this app follows. Keep them minimal and consistent.

## Settings: how inputs are done

Settings is one scrollable screen. Each group has a small section label and, below it, a panel (rounded,
`surfaceContainer` fill, 1dp `outlineVariant` border). Rows inside a panel are separated by `HorizontalDivider`.

| Input | Use for | How |
|---|---|---|
| Pills | 2-3 short options shown inline | One row of equal-width selectable pills, min height 52dp, 16dp corners. Selected = `secondaryContainer` fill, `primary` border and text; unselected = `outlineVariant` border. One tap applies it. |
| Radio rows | 4+ options or long labels (inside a choice dialog) | Whole row is `selectable(role = Role.RadioButton)`, min height 64dp, title + optional subtitle, `RadioButton(onClick = null)` at the end. One tap applies it. |
| Switch rows | on/off | Title, subtitle, `Switch` at the end; whole row toggles. |
| Link/action rows | open a dialog or action | Title + subtitle, min height 48dp. |
| Value rows | pick one of several (reminder day, theme, language) | Title with the current value at the end; tapping opens a dialog of radio rows. One tap applies it and closes the dialog. |

- Changes apply immediately; there is no Save button.
- Touch targets are at least 48dp. Selection is never shown by colour alone (border, radio or check too).
- All text comes from string resources.

## Confirming a destructive action

Anything that deletes from the phone, or that a mistake would make unreadable (encryption), is confirmed in a dialog:
the title asks the question ("Delete from the phone?"), the text says what happens and what stays safe ("Their copies
stay on Drive A…"), and the confirm button names the action ("Delete from phone", "Turn off"), never just "OK".
Such actions are helper settings, behind the PIN.

## Language selector

- A "Language" value row in the "Appearance" panel of Settings, showing the current language; tapping it opens a dialog
  of radio rows: **System default** first, then every shipped language.
- Each language is shown in its own name (English, Español, ...), not translated.
- Default is **System default**: the app uses the system language if it ships it, otherwise English.
  English lives in `values/`; each extra language is a `values-xx/` folder.
- Implementation (`settings/AppLanguage.kt`; the app has no AppCompat dependency, do not add one for this):
  - List the shipped languages in `res/xml/locales_config.xml`, referenced with `android:localeConfig` on
    `<application>`, and in `AppLanguage.supported` (the list Settings shows; a unit test keeps the two in step).
  - Android 13+: `LocaleManager.applicationLocales` (an empty list = follow system). The platform persists the
    choice and recreates the activity; it is not stored in the app preferences.
  - Android 12 and older: the tag is saved in the small `language` preferences file and applied in
    `attachBaseContext` of `App` and `MainActivity` (`AppLanguage.wrap`); changing it also updates the application
    context and recreates the activity. Keep this fallback: the app runs on Android 8+.

## Theme selector

- A "Theme" value row in the "Appearance" panel of Settings, showing the current mode; tapping it opens a dialog of
  radio rows: **System**, **Light**, **Dark**.
- Default is **System**. Persist the mode (enum `ThemeMode { SYSTEM, LIGHT, DARK }`, default `SYSTEM`).
- `AppTheme(mode)` in `ui/theme/Theme.kt` picks dark when `mode == DARK`, or when `mode == SYSTEM` and
  `isSystemInDarkTheme()`.

## Version and About

- Last item of Settings: a centred text button (min height 48dp), `bodySmall`, `onSurfaceVariant`, reading
  `<app name> v<version name>`.
- Tapping it opens an `AlertDialog` titled **About** with, stacked:
  1. app name (`titleMedium`)
  2. `Version <name> (build <code>)`
  3. the project URL in `primary` colour, underlined and clickable (min height 48dp): tapping it opens it with
     `ACTION_VIEW`, with a toast if no browser is found
- One button: **Close**.
- Values come from `R.string.app_name` and `BuildConfig.VERSION_NAME`, `VERSION_CODE`, `APP_URL`; never hard-code them.

## Suggested string keys

`settings_title`, `settings_section_language`, `settings_section_theme`, `language_system`, `theme_system`,
`theme_light`, `theme_dark`, `settings_version` (`%1$s v%2$s`), `about_title`, `about_version`
(`Version %1$s (build %2$d)`), `about_no_browser`, `action_close`.
