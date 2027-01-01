Unicode true
Name "NearDrop ${PRODUCT_VERSION}"
Caption "NearDrop Setup"
OutFile "${INSTALLER_EXE}"
InstallDir "$LOCALAPPDATA\Programs\NearDrop"
RequestExecutionLevel user
SetCompressor /SOLID lzma
SetCompressorDictSize 32
ShowInstDetails show
ShowUninstDetails show
VIProductVersion "${PRODUCT_VERSION}.0"
VIAddVersionKey "ProductName" "NearDrop"
VIAddVersionKey "FileDescription" "NearDrop Windows setup"
VIAddVersionKey "FileVersion" "${PRODUCT_VERSION}"
VIAddVersionKey "CompanyName" "NearDrop"
VIAddVersionKey "LegalCopyright" "NearDrop"
!include "MUI2.nsh"
!include "x64.nsh"
!include "LogicLib.nsh"
!define MUI_ICON "${APP_ICON}"
!define MUI_UNICON "${APP_ICON}"
!define MUI_ABORTWARNING
!define MUI_WELCOMEPAGE_TITLE "NearDrop on Windows"
!define MUI_WELCOMEPAGE_TEXT "Install private nearby file sharing for this Windows account. No account, cloud service or administrator access is required. Close NearDrop if it is running.$\r$\n$\r$\nChoose Next to install."
!define MUI_FINISHPAGE_TEXT "NearDrop is ready. Open NearDrop in your Start menu or right-click a local file and select Send with NearDrop."
!insertmacro MUI_PAGE_WELCOME
!insertmacro MUI_PAGE_INSTFILES
!insertmacro MUI_PAGE_FINISH
!insertmacro MUI_UNPAGE_CONFIRM
!insertmacro MUI_UNPAGE_INSTFILES
!insertmacro MUI_LANGUAGE "English"
Var InstanceHandle

; Match Java LaunchInbox's first-byte instance lock. Never overwrite/delete
; executable files while the app owns it. Keep the lock until Setup exits.
!macro GuardInstance PREFIX
Function ${PREFIX}AcquireInstanceLock
  CreateDirectory "$LOCALAPPDATA\NearDrop"
  System::Call 'kernel32::CreateFileW(w "$LOCALAPPDATA\NearDrop\instance.lock",i 0xC0000000,i 3,p 0,i 4,i 0x80,p 0)p.r0'
  ${If} $0 == -1
    MessageBox MB_OK|MB_ICONSTOP "Cannot access NearDrop local state. Close the app and try again."
    Abort
  ${EndIf}
  System::Call 'kernel32::LockFile(p r0,i 0,i 0,i 1,i 0)i.r1'
  ${If} $1 == 0
    System::Call 'kernel32::CloseHandle(p r0)'
    MessageBox MB_OK|MB_ICONSTOP "NearDrop is running. Close it completely before continuing."
    Abort
  ${EndIf}
  StrCpy $InstanceHandle $0
FunctionEnd
Function ${PREFIX}.onGUIEnd
  ${If} $InstanceHandle != 0
    System::Call 'kernel32::UnlockFile(p $InstanceHandle,i 0,i 0,i 1,i 0)'
    System::Call 'kernel32::CloseHandle(p $InstanceHandle)'
  ${EndIf}
FunctionEnd
!macroend

; .onGUIEnd for installer and un.onGUIEnd for uninstaller are different names.
!insertmacro GuardInstance ""
Function un.AcquireInstanceLock
  CreateDirectory "$LOCALAPPDATA\NearDrop"
  System::Call 'kernel32::CreateFileW(w "$LOCALAPPDATA\NearDrop\instance.lock",i 0xC0000000,i 3,p 0,i 4,i 0x80,p 0)p.r0'
  ${If} $0 == -1
    MessageBox MB_OK|MB_ICONSTOP "Cannot access NearDrop local state. Close the app and try again."
    Abort
  ${EndIf}
  System::Call 'kernel32::LockFile(p r0,i 0,i 0,i 1,i 0)i.r1'
  ${If} $1 == 0
    System::Call 'kernel32::CloseHandle(p r0)'
    MessageBox MB_OK|MB_ICONSTOP "NearDrop is running. Close it completely before continuing."
    Abort
  ${EndIf}
  StrCpy $InstanceHandle $0
FunctionEnd
Function un.onGUIEnd
  ${If} $InstanceHandle != 0
    System::Call 'kernel32::UnlockFile(p $InstanceHandle,i 0,i 0,i 1,i 0)'
    System::Call 'kernel32::CloseHandle(p $InstanceHandle)'
  ${EndIf}
FunctionEnd
Function .onInit
  SetShellVarContext current
  ${IfNot} ${RunningX64}
    MessageBox MB_OK|MB_ICONSTOP "This package requires 64-bit Windows."
    Abort
  ${EndIf}
  SetRegView 64
  StrCpy $INSTDIR "$LOCALAPPDATA\Programs\NearDrop"
  StrCpy $InstanceHandle 0
  Call AcquireInstanceLock
  ; Refuse to overwrite a directory that is not our installed app.
  IfFileExists "$INSTDIR\*.*" 0 done
  IfFileExists "$INSTDIR\.neardrop-install" done 0
    MessageBox MB_OK|MB_ICONSTOP "The NearDrop program destination is occupied by an unrelated folder. Move it before installing."
    Abort
done:
FunctionEnd
Function un.onInit
  SetShellVarContext current
  SetRegView 64
  StrCpy $INSTDIR "$LOCALAPPDATA\Programs\NearDrop"
  StrCpy $InstanceHandle 0
  IfFileExists "$INSTDIR\.neardrop-install" 0 notInstalled
  Call un.AcquireInstanceLock
  Goto done
notInstalled:
  MessageBox MB_OK|MB_ICONSTOP "The NearDrop installation could not be verified."
  Abort
done:
FunctionEnd
Section "NearDrop application" SEC_APP
  SetOutPath "$INSTDIR"
  SetOverwrite on
  ; Reserve this exact program folder so an interrupted first install can be repaired.
  ClearErrors
  FileOpen $0 "$INSTDIR\.neardrop-install" w
  IfErrors 0 markerReady
    MessageBox MB_OK|MB_ICONSTOP "Cannot create the NearDrop program folder."
    Abort
markerReady:
  ClearErrors
  FileWrite $0 "NearDrop Windows installation"
  FileClose $0
  IfErrors failedInstall
  ClearErrors
  File /r "${PAYLOAD_DIR}\*"
  IfErrors failedInstall
  ClearErrors
  WriteUninstaller "$INSTDIR\Uninstall.exe"
  IfErrors failedInstall
  CreateDirectory "$SMPROGRAMS\NearDrop"
  CreateShortcut "$SMPROGRAMS\NearDrop\NearDrop.lnk" "$INSTDIR\NearDrop.exe"
  CreateShortcut "$SMPROGRAMS\NearDrop\Uninstall NearDrop.lnk" "$INSTDIR\Uninstall.exe"
  WriteRegStr HKCU "Software\Microsoft\Windows\CurrentVersion\Uninstall\NearDrop" "DisplayName" "NearDrop"
  WriteRegStr HKCU "Software\Microsoft\Windows\CurrentVersion\Uninstall\NearDrop" "DisplayVersion" "${PRODUCT_VERSION}"
  WriteRegStr HKCU "Software\Microsoft\Windows\CurrentVersion\Uninstall\NearDrop" "Publisher" "NearDrop"
  WriteRegStr HKCU "Software\Microsoft\Windows\CurrentVersion\Uninstall\NearDrop" "InstallLocation" "$INSTDIR"
  WriteRegStr HKCU "Software\Microsoft\Windows\CurrentVersion\Uninstall\NearDrop" "DisplayIcon" "$INSTDIR\NearDrop.exe"
  WriteRegStr HKCU "Software\Microsoft\Windows\CurrentVersion\Uninstall\NearDrop" "UninstallString" '$\"$INSTDIR\Uninstall.exe$\"'
  WriteRegStr HKCU "Software\Microsoft\Windows\CurrentVersion\Uninstall\NearDrop" "QuietUninstallString" '$\"$INSTDIR\Uninstall.exe$\" /S'
  WriteRegDWORD HKCU "Software\Microsoft\Windows\CurrentVersion\Uninstall\NearDrop" "NoModify" 1
  WriteRegDWORD HKCU "Software\Microsoft\Windows\CurrentVersion\Uninstall\NearDrop" "NoRepair" 1
  WriteRegDWORD HKCU "Software\Microsoft\Windows\CurrentVersion\Uninstall\NearDrop" "EstimatedSize" ${ESTIMATED_KB}
  ; This context menu selects a local file; Java queues it, but never sends it
  ; without fresh application-level receiver consent. One selection per click.
  WriteRegStr HKCU "Software\Classes\*\shell\NearDropShare" "" "Send with NearDrop"
  WriteRegStr HKCU "Software\Classes\*\shell\NearDropShare" "Icon" "$INSTDIR\NearDrop.exe"
  WriteRegStr HKCU "Software\Classes\*\shell\NearDropShare" "MultiSelectModel" "Single"
  WriteRegStr HKCU "Software\Classes\*\shell\NearDropShare\command" "" '$\"$INSTDIR\NearDrop.exe$\" --share $\"%1$\"'
  System::Call 'shell32::SHChangeNotify(i 0x08000000,i 0,p 0,p 0)'
  Goto installed
failedInstall:
  MessageBox MB_OK|MB_ICONSTOP "Setup could not finish copying the application. Close NearDrop and run Setup again to repair it."
  Abort
installed:
SectionEnd
Section "Uninstall"
  ; Remove only known app payload files and our own shortcuts/registry keys.
  ; No recursive deletion of LOCALAPPDATA, Downloads or user-owned data.
  ClearErrors
  !include "${UNINSTALL_LIST}"
  Delete "$INSTDIR\.neardrop-install"
  Delete "$INSTDIR\Uninstall.exe"
  RMDir "$INSTDIR"
  Delete "$SMPROGRAMS\NearDrop\NearDrop.lnk"
  Delete "$SMPROGRAMS\NearDrop\Uninstall NearDrop.lnk"
  RMDir "$SMPROGRAMS\NearDrop"
  DeleteRegKey HKCU "Software\Classes\*\shell\NearDropShare"
  DeleteRegKey HKCU "Software\Microsoft\Windows\CurrentVersion\Uninstall\NearDrop"
  System::Call 'shell32::SHChangeNotify(i 0x08000000,i 0,p 0,p 0)'
SectionEnd
