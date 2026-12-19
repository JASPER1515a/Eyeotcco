"""Build the multilingual per-user MSI from the verified Eyeotcco payload (Windows Python 3.12)."""
import argparse
import ctypes
import hashlib
import json
import os
from pathlib import Path
import shutil
import struct
import tempfile
import uuid
import warnings

warnings.filterwarnings("ignore", category=DeprecationWarning, module="__main__")
import msilib as m
import msilib.schema as schema
import msilib.sequence as sequences
from cabinet import create_cabinet


UPGRADE = "{38CF098F-1B91-48FD-B01D-3CD7303DF87F}"
PRODUCT_VERSION = (Path(__file__).resolve().parents[1] / "VERSION").read_text(encoding="ascii").strip()
PROGID = "Eyeotcco.MMI"
PRODUCT = "Eyeotcco Beta " + PRODUCT_VERSION

# Use the user's language for the custom dialogs, including maintenance and
# repair. English is the default for any other Windows language.
UI_TEXT = {
    "WelcomeTitle": ("Install Eyeotcco", "이엇꼬를 설치합니다", "Eyeotcco をインストール"),
    "WelcomeBody": (
        "Eyeotcco is an unofficial derivative of MabiIcco by fourthline. For questions and bug reports about Eyeotcco, contact its maintainer on GitHub.",
        "이 프로그램은 fourthline이 제작한 MabiIcco를 기반으로 한 비공식 파생 버전입니다. 파생 버전에 관한 문의 및 버그 신고는 없는별 GitHub로 보내 주세요.",
        "Eyeotcco は fourthline 氏の MabiIcco をもとにした非公式の派生版です。お問い合わせや不具合の報告は Eyeotcco の GitHub へお願いします。"),
    "MaintainTitle": ("Manage Eyeotcco", "이엇꼬 설치 관리", "Eyeotcco のメンテナンス"),
    "MaintainBody": ("Repair the installation or remove Eyeotcco from this account.",
                     "설치 파일을 복구하거나 이 계정에서 이엇꼬를 제거할 수 있습니다.",
                     "インストールしたファイルを修復するか、このアカウントから Eyeotcco をアンインストールできます。"),
    "DoneTitle": ("Installation complete", "설치를 마쳤습니다", "インストールが完了しました"),
    "DoneBody": ("To open scores in Eyeotcco, open Default apps, search for .mmi and select Eyeotcco.",
                 "아래 버튼을 누른 뒤 기본 앱 화면에서 .mmi를 검색하고 이엇꼬를 선택하세요.",
                 "下のボタンから既定のアプリを開き、.mmi を検索して Eyeotcco を選んでください。"),
    "FailedTitle": ("Installation failed", "설치를 마치지 못했습니다", "インストールできませんでした"),
    "FailedBody": ("Check the Windows Installer error message and try again.",
                   "Windows Installer 오류 메시지를 확인한 뒤 다시 시도해 주세요.",
                   "Windows Installer のエラーを確認し、もう一度お試しください。"),
    "AbortedTitle": ("Installation canceled", "설치를 취소했습니다", "インストールをキャンセルしました"),
    "AbortedBody": ("Close this window to exit Setup.", "창을 닫아 설치를 종료하세요.",
                    "このウィンドウを閉じてください。"),
    "Install": ("Install", "설치", "インストール"),
    "Cancel": ("Cancel", "취소", "キャンセル"),
    "Repair": ("Repair", "복구", "修復"),
    "Remove": ("Remove", "제거", "削除"),
    "Close": ("Close", "닫기", "閉じる"),
    "Settings": ("Open Default apps", "기본 앱 설정 열기", "既定のアプリを開く"),
    "Removed": ("Eyeotcco has been removed", "이엇꼬를 제거했습니다", "Eyeotcco をアンインストールしました"),
    "Progress": ("Setup in progress", "설치 작업을 진행하고 있습니다", "セットアップ中です"),
    "Newer": ("A newer version of Eyeotcco is already installed.", "더 최신 버전의 이엇꼬가 설치되어 있습니다.",
              "このパソコンには新しいバージョンの Eyeotcco がインストールされています。"),
    "PerUser": ("Install Eyeotcco for the current account.", "이엇꼬는 현재 사용자 계정에 설치합니다.",
                "Eyeotcco は現在のアカウントにインストールしてください。"),
    "AppDescription": ("Mabinogi Mobile MMI score editor", "마비노기 모바일 MMI 악보 편집기", "マビノギモバイル用 MMI 楽譜エディター"),
    "ScoreFile": ("Eyeotcco MMI score", "이엇꼬 MMI 악보", "Eyeotcco MMI 楽譜"),
}


def localize_ui(add):
    # Type 51 actions set MSI properties without launching an external process.
    # The execute sequence can also run independently for a silent installation.
    for index, (key, (english, korean, japanese)) in enumerate(UI_TEXT.items()):
        prop = "Ui" + key
        add("Property", [(prop, english)])
        for lang, value, condition in [
            ("Ko", korean, "UserLanguageID = 1042 OR UserLanguageID = 2066"),
            ("Ja", japanese, "UserLanguageID = 1041"),
        ]:
            action = "Set" + lang + key
            add("CustomAction", [(action, 51, prop, value)])
            seq = 10 + index * 2 + (lang == "Ja")
            for table in ("InstallUISequence", "InstallExecuteSequence"):
                add(table, [(action, condition, seq)])


def guid(name):
    return "{" + str(uuid.uuid5(uuid.UUID(UPGRADE.strip("{}")), name)).upper() + "}"


def file_id(prefix, name):
    return prefix + hashlib.sha256(name.casefold().encode("utf-8")).hexdigest()[:24]


def filename_pair(name, number, prefix="E"):
    # Files and directories share a DOS namespace. Use a separate prefix for each.
    return f"{prefix}{number:07X}|" + name


def author_features(add, files):
    # Windows Installer limits each feature to 1,600 components. Each file is
    # one component, and the shell integration also belongs to the editor.
    reader = sorted(rel for rel in files if Path(rel).parts[0].casefold() == "omr")
    if len(files) - len(reader) + 1 > 1600:
        raise ValueError("Editor exceeds the MSI limit of 1,600 components per feature")
    add("Feature", [("Editor", None, "Eyeotcco", "MMI Editor", None, 1, "INSTALLDIR", 0)])
    groups = {}
    batch_size = 1500
    for start in range(0, len(reader), batch_size):
        feature = f"Reader{start // batch_size + 1:03d}"
        # Hide the batches and keep them with Editor (FollowParent | UIDisallowAbsent).
        add("Feature", [(feature, "Editor", "Sheet music reader", None, 0, 1, "INSTALLDIR", 2 | 16)])
        for rel in reader[start:start + batch_size]:
            groups[rel] = feature
    return groups


def read_release(src):
    # Windows TEMP can use an 8.3 alias. Compare canonical paths on both sides.
    src = src.resolve(strict=True)
    manifest = src / "파일검증.json"
    data = json.loads(manifest.read_text("utf-8-sig"))
    if data["product"] != "Eyeotcco" or data["version"] != "Beta-" + PRODUCT_VERSION:
        raise ValueError(f"Expected the Eyeotcco Beta {PRODUCT_VERSION} distribution")
    files = {}
    for entry in data["files"]:
        rel = entry["path"]
        path = (src / rel).resolve(strict=True)
        if not path.is_relative_to(src) or Path(rel).parts[0].lower() == "user-data":
            raise ValueError(f"Unexpected release member: {rel}")
        if path.stat().st_size != entry["bytes"] or hashlib.sha256(path.read_bytes()).hexdigest() != entry["sha256"]:
            raise ValueError(f"Release file failed verification: {rel}")
        files[rel] = path
    files[manifest.name] = manifest
    return files


def version_info(path):
    version = ctypes.create_unicode_buffer(64)
    language = ctypes.create_unicode_buffer(64)
    vn, ln = ctypes.c_uint(64), ctypes.c_uint(64)
    status = ctypes.windll.msi.MsiGetFileVersionW(str(path), version, ctypes.byref(vn), language, ctypes.byref(ln))
    return (version.value, language.value or None) if status == 0 and version.value else (None, None)


def author_ui(add):
    add("TextStyle", [("BodyFont", "MS Shell Dlg", 9, None, 0),
                      ("TitleFont", "MS Shell Dlg", 14, None, 1)])
    specs = [
        ("Welcome", [("Install", "Return"), ("Cancel", "Exit")]),
        ("Maintain", [("Repair", "Return"), ("Remove", "Return"), ("Cancel", "Exit")]),
        ("Done", [("Close", "Return")]),
        ("Failed", [("Close", "Return")]),
        ("Aborted", [("Close", "Return")]),
    ]
    for name, buttons in specs:
        first = buttons[0][0]
        cancel = buttons[-1][0]
        add("Dialog", [(name, 50, 50, 340, 150, 3, PRODUCT, first, first, cancel)])
        add("Control", [
            (name, "Heading", "Text", 15, 14, 310, 23, 3, None, "{\\TitleFont}" + f"[Ui{name}Title]", None, None),
            (name, "Body", "Text", 16, 46, 307, 40, 3, None, f"[Ui{name}Body]", None, None),
            (name, "Rule", "Line", 0, 111, 340, 1, 1, None, None, None, None)])
        for i, (key, end) in enumerate(buttons):
            next_key = buttons[(i+1) % len(buttons)][0]
            if name == "Done":
                next_key = "Settings"
            elif len(buttons) == 1:
                next_key = None
            add("Control", [(name, key, "PushButton", 325-60*(len(buttons)-i), 121, 55, 18,
                             3, None, f"[Ui{key}]", next_key, None)])
            if key == "Repair":
                add("ControlEvent", [(name, key, "[REINSTALLMODE]", "omus", "1", 1),
                                     (name, key, "Reinstall", "ALL", "1", 2)])
            elif key == "Remove":
                add("ControlEvent", [(name, key, "Remove", "ALL", "1", 1),
                                     (name, key, "[REMOVE]", "ALL", "1", 2)])
            add("ControlEvent", [(name, key, "EndDialog", end, "1", 3)])
        if name == "Done":
            add("Control", [(name, "Settings", "PushButton", 16, 80, 125, 21, 3, None,
                 "[UiSettings]",
                 "Close", None)])
            add("ControlEvent",[(name,"Settings","DoAction","OpenDefaultApps","1",1)])
            add("Control",[(name,"Removed","Text",15,14,310,24,2,None,
                            "{\\TitleFont}[UiRemoved]",None,None)])
            add("ControlCondition",[(name,c,"Hide",'REMOVE~="ALL"') for c in ("Heading","Body","Settings")])
            add("ControlCondition",[(name,"Removed","Show",'REMOVE~="ALL"')])
    add("Dialog", [("Progress",50,50,340,105,1,PRODUCT,"Title",None,None)])
    add("Control", [
        ("Progress","Title","Text",16,15,306,23,3,None,"{\\TitleFont}[UiProgress]",None,None),
        ("Progress","Bar","ProgressBar",16,56,306,12,65537,None,None,None,None)])
    add("EventMapping",[("Progress","Bar","SetProgress","Progress")])


def build(src, output):
    files = read_release(src)
    output.parent.mkdir(parents=True, exist_ok=True)
    with tempfile.TemporaryDirectory(prefix="eyeotcco-msi-", ignore_cleanup_errors=True) as tmp_name:
        tmp = Path(tmp_name).resolve()
        db = m.init_database(str(tmp/"setup.msi"), schema, "Eyeotcco Beta " + PRODUCT_VERSION, guid("product/"+PRODUCT_VERSION),
                             PRODUCT_VERSION, "Eyeotcco")
        cp = tmp/"_ForceCodepage.idt"
        # Both hangul filenames and Japanese dialog strings must round-trip.
        cp.write_bytes(b"\r\n\r\n65001\t_ForceCodepage\r\n")
        del db
        api = ctypes.windll.msi
        handle = ctypes.c_uint()
        def check(code):
            if code:
                raise OSError(code, ctypes.FormatError(code))
        check(api.MsiOpenDatabaseW(str(tmp/"setup.msi"), ctypes.c_void_p(1), ctypes.byref(handle)))
        try:
            check(api.MsiDatabaseImportW(handle, str(tmp), cp.name))
            check(api.MsiDatabaseCommit(handle))
        finally:
            api.MsiCloseHandle(handle)
        db = m.OpenDatabase(str(tmp/"setup.msi"), m.MSIDBOPEN_TRANSACT)
        def add(tbl, rows):
            m.add_data(db, tbl, rows)
        for key, value in [("ProductLanguage","0"), ("ProductName",PRODUCT)]:
            view = db.OpenView(f"UPDATE `Property` SET `Value`=? WHERE `Property`='{key}'")
            rec = m.CreateRecord(1)
            rec.SetString(1, value)
            view.Execute(rec)
            view.Close()
        si = db.GetSummaryInformation(20)
        for k,v in [(m.PID_CODEPAGE,1252),(m.PID_TEMPLATE,"x64;0"),(m.PID_SUBJECT,"Eyeotcco Beta " + PRODUCT_VERSION),
                    (m.PID_PAGECOUNT,500),(m.PID_WORDCOUNT,10),(m.PID_APPNAME,"Eyeotcco MSI Packaging")]:
            si.SetProperty(k,v)
        si.Persist()
        del si
        add("Property",[("UpgradeCode",UPGRADE),("DefaultUIFont","BodyFont"),("ARPPRODUCTICON","EyeotccoIcon.exe"),
                        ("SecureCustomProperties","OLDERPRODUCT;NEWERPRODUCT"),("INSTALLLEVEL","1")])
        add("Upgrade", [(UPGRADE,None,PRODUCT_VERSION,None,0,None,"OLDERPRODUCT"),
                        (UPGRADE,PRODUCT_VERSION,None,None,2,None,"NEWERPRODUCT")])
        add("LaunchCondition", [('Installed OR NOT NEWERPRODUCT',"[UiNewer]"),
                                ('NOT ALLUSERS',"[UiPerUser]")])
        add("Directory",[("TARGETDIR",None,"SourceDir"),("LocalAppDataFolder","TARGETDIR","."),
                         ("ProgramsDir","LocalAppDataFolder","Programs"),("INSTALLDIR","ProgramsDir","Eyeotcco"),
                         ("ProgramMenuFolder","TARGETDIR","."),("WindowsFolder","TARGETDIR",".")])
        dirs = sorted({p for r in files for p in Path(r).parents if p != Path(".")},key=lambda p:(len(p.parts),str(p)))
        dir_ids = {Path("."):"INSTALLDIR"}
        for i,path in enumerate(dirs,1):
            dir_ids[path]=file_id("D",path.as_posix())
            add("Directory",[(dir_ids[path],dir_ids[path.parent],filename_pair(path.name,i,"D"))])
        reader_groups = author_features(add, files)
        def component(cid, directory, ident, feature="Editor"):
            reg_id = "K"+cid
            add("Component",[(cid,guid(ident),directory,260,None,reg_id)])
            add("FeatureComponents",[(feature,cid)])
            add("Registry",[(reg_id,1,r"Software\Eyeotcco\Installer\Components",cid,"1",cid)])
        cab_files = []
        ids = {}
        for i, (rel,path) in enumerate(sorted(files.items()),1):
            fid = file_id("F",rel)
            cid = file_id("C",rel)
            ids[rel]=fid
            relpath = Path(rel)
            component(cid,dir_ids[relpath.parent],"file/"+rel.casefold(),reader_groups.get(rel,"Editor"))
            version,language = version_info(path)
            add("File",[(fid,cid,filename_pair(path.name,i),path.stat().st_size,version,language,512,i)])
            if not version:
                h = struct.unpack("<4i",hashlib.md5(path.read_bytes()).digest())
                add("MsiFileHash",[(fid,0,*h)])
            staged = tmp/f"{i:04d}.bin"
            shutil.copyfile(path,staged)
            cab_files.append((str(staged),fid))
        component("Integration","INSTALLDIR","shell/integration")
        exe = "[#"+ids["Eyeotcco.exe"]+"]"
        icon = "[#"+ids["app/Eyeotcco.ico"]+"]"
        command = '"'+exe+'" "%1"'
        cap = r"Software\Eyeotcco\Capabilities"
        app = r"Software\Classes\Applications\Eyeotcco.exe"
        pid = "Software\\Classes\\" + PROGID
        assoc_rows = [
            (cap,"ApplicationName","Eyeotcco"),(cap,"ApplicationDescription","[UiAppDescription]"),
            (cap,"ApplicationIcon",icon+",0"),(cap+r"\FileAssociations",".mmi",PROGID),
            (r"Software\RegisteredApplications","Eyeotcco",cap),
            (pid,None,"[UiScoreFile]"),(pid+r"\DefaultIcon",None,icon+",0"),
            (pid+r"\shell",None,"open"),(pid+r"\shell\open\command",None,command),
            (app,"FriendlyAppName","Eyeotcco"),(app+r"\SupportedTypes",".mmi",""),
            (app+r"\shell\open\command",None,command),
            (r"Software\Classes\.mmi\OpenWithProgids",PROGID,"")]
        for i,(key,name,value) in enumerate(assoc_rows):
            add("Registry",[(f"Assoc{i}",1,key,name,value,"Integration")])
        add("Icon",[("EyeotccoIcon.exe",m.Binary(str(src/"app/Eyeotcco.ico")))])
        # Non-advertised shortcuts use the launcher's embedded icon at its stable
        # install path. Avoid a product-version-specific Windows Installer icon
        # cache reference; retain the Icon row for Add/Remove Programs only.
        add("Shortcut",[("StartMenu","ProgramMenuFolder","Eyeotcco","Integration",exe,None,
                         "MMI Editor",None,None,None,1,"INSTALLDIR")])
        # All user-authored files and settings are outside the MSI file table.
        for directory in dir_ids.values():
            add("RemoveFile",[("Rm"+directory,"Integration",None,directory,2)])
        ex = dict((a,(c,n)) for a,c,n in sequences.InstallExecuteSequence)
        names = ("FindRelatedProducts","LaunchConditions","CostInitialize","FileCost","CostFinalize",
                 "InstallValidate","InstallInitialize","RemoveExistingProducts","ProcessComponents","UnpublishFeatures",
                 "RemoveRegistryValues","RemoveShortcuts","RemoveFiles","RemoveFolders","InstallFiles",
                 "CreateShortcuts","WriteRegistryValues","RegisterUser","RegisterProduct","PublishFeatures",
                 "PublishProduct","InstallFinalize")
        ex.update(LaunchConditions=(None,300),RemoveExistingProducts=("OLDERPRODUCT",1510))
        add("InstallExecuteSequence",[(a,*ex[a]) for a in names])
        # The old MSI owns its bundled DLS and will remove it even when the old
        # updater started this installation. Run from the new MSI's Binary table
        # before that uninstall, for both interactive and silent upgrades.
        add("Binary", [("SoundpackMigration", m.Binary(str(files["Eyeotcco.Update.exe"])))])
        add("CustomAction", [("PreserveSoundpack", 2, "SoundpackMigration",
                             r'--preserve-soundpack "[INSTALLDIR]soundpack\Eopneunbyeol.dls" "[LocalAppDataFolder]Eyeotcco\SoundPacks\Eopneunbyeol\Eopneunbyeol.dls"')])
        add("InstallExecuteSequence", [("PreserveSoundpack", "OLDERPRODUCT AND NOT Installed", 1499)])
        add("AdminExecuteSequence",sequences.AdminExecuteSequence)
        add("AdminUISequence",[row for row in sequences.AdminUISequence if row[2]>0])
        add("CustomAction",[("OpenDefaultApps",18,ids["Eyeotcco.Update.exe"],"--default-apps")])
        localize_ui(add)
        author_ui(add)
        add("InstallUISequence",[
            ("FindRelatedProducts",None,200),("LaunchConditions",None,300),("CostInitialize",None,800),
            ("FileCost",None,900),("CostFinalize",None,1000),("Welcome","NOT Installed",1100),
            ("Maintain",'Installed AND NOT REMOVE AND NOT REINSTALL',1110),("Progress",None,1180),
            ("ExecuteAction",None,1300),("Done",None,-1),
            ("Aborted",None,-2),("Failed",None,-3)])
        cab = tmp/"payload.cab"
        create_cabinet(cab, cab_files)
        add("Media",[(1,len(cab_files),None,"#payload.cab",None,None)])
        m.add_stream(db,"payload.cab",str(cab))
        db.Commit()
        del view,db
        published = output.with_name("." + uuid.uuid4().hex + ".msi")
        try:
            shutil.copyfile(tmp/"setup.msi",published)
            os.replace(published,output)
        finally:
            published.unlink(missing_ok=True)
        print(f"{output}: {output.stat().st_size:,} bytes; {len(files)} payload files")


if __name__ == "__main__":
    parser = argparse.ArgumentParser()
    parser.add_argument("source",type=Path)
    parser.add_argument("output",type=Path)
    args = parser.parse_args()
    build(args.source.resolve(),args.output.resolve())
