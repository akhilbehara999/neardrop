Unicode true
Name "NearDrop"
Caption "NearDrop"
RequestExecutionLevel user
SilentInstall silent
AutoCloseWindow true
ShowInstDetails nevershow
Icon "${APP_ICON}"
OutFile "${LAUNCHER_EXE}"
VIProductVersion "${PRODUCT_VERSION}.0"
VIAddVersionKey "ProductName" "NearDrop"
VIAddVersionKey "FileDescription" "NearDrop local file sharing launcher"
VIAddVersionKey "FileVersion" "${PRODUCT_VERSION}"
VIAddVersionKey "CompanyName" "NearDrop"
VIAddVersionKey "LegalCopyright" "NearDrop"
!include "FileFunc.nsh"
Section
  IfFileExists "$EXEDIR\runtime\bin\javaw.exe" 0 missing
  IfFileExists "$EXEDIR\NearDrop.jar" 0 missing
  ${GetParameters} $0
  SetOutPath "$EXEDIR"
  ; No cmd.exe or PowerShell: the original Unicode argv tail is passed
  ; directly after -jar, not interpreted as JVM switches or shell syntax.
  ClearErrors
  Exec '"$EXEDIR\runtime\bin\javaw.exe" -jar "$EXEDIR\NearDrop.jar" $0'
  IfErrors missing done
missing:
  MessageBox MB_OK|MB_ICONSTOP "NearDrop could not start. Reinstall the complete Windows package."
done:
SectionEnd
