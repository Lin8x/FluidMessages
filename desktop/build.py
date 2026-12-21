"""Builds the FluidMessages Web desktop app for the system this runs on, into dist/.

    python desktop/build.py --version 0.33.0

Windows makes FluidMessages-Web-<version>-Windows.exe, a per-user .msi installer (when WiX is installed), a portable
-Windows-portable.zip, and, for the Microsoft Store, an .msix (unsigned: the Store signs it). macOS makes
FluidMessages-Web-<version>-macOS.dmg on Apple silicon and -macOS-Intel.dmg on Intel. Linux makes the
-Linux-<arch>.AppImage (when appimagetool is available), a -Linux-<arch>.tar.gz (x86_64 or aarch64), and a .deb and an .rpm when dpkg-deb and
rpmbuild are installed. Needs
PyInstaller and Pillow: pip install pyinstaller pillow. GitHub Actions runs this on each system for every release.
"""
import argparse
import os
import platform
import shutil
import subprocess
import sys
import tarfile
import zipfile
from pathlib import Path

ROOT = Path(__file__).resolve().parent.parent
# Linux builds follow the machine they're built on: x86_64 computers, and ARM64 for Linux phones (PinePhone, Librem 5,
# postmarketOS) and ARM computers. (uname name, Debian name)
LINUX_ARCH = {"x86_64": ("x86_64", "amd64"), "aarch64": ("aarch64", "arm64"), "arm64": ("aarch64", "arm64")}.get(
    platform.machine().lower(), ("x86_64", "amd64"))
NAME = "FluidMessages Web"
SERVER_MODULES = ["main", "auth", "accounts", "cloud_backup", "companion_tls", "link_fetch", "protocol_gateway", "irc_client", "matrix_e2ee", "xmpp_client",
                  "xmpp_omemo", "omemo_legacy", "omemo_trust", "updates", "desktop_window", "lan_announce", "nearby_pair",
                  "telegram_client"]


def icons(work):
    from PIL import Image
    image = Image.open(ROOT / "server/icons/icon-512.png").convert("RGBA")
    image.save(work / "icon.ico", sizes=[(16, 16), (32, 32), (48, 48), (64, 64), (128, 128), (256, 256)])
    image.save(work / "icon.icns")
    image.resize((256, 256)).save(work / "icon.png")


def pyinstaller(work, system):
    data = f"{ROOT / 'server'}{os.pathsep}server"
    command = [sys.executable, "-m", "PyInstaller", "--noconfirm", "--clean", "--name", NAME,
               "--distpath", str(work / "dist"), "--workpath", str(work / "build"), "--specpath", str(work),
               "--add-data", data, "--paths", str(ROOT / "server")]
    for module in SERVER_MODULES:
        command += ["--hidden-import", module]
    for optional in ("cryptography", "slixmpp", "aiohttp", "nio", "omemo", "doubleratchet", "x3dh", "xeddsa", "telethon"):
        try:
            __import__(optional)
            command += ["--collect-all", optional]
        except ImportError:
            pass
    if system == "Windows":
        command += ["--onefile", "--windowed", "--icon", str(work / "icon.ico")]
    elif system == "Darwin":
        command += ["--windowed", "--icon", str(work / "icon.icns"), "--osx-bundle-identifier", "org.fluidmessages.web"]
    else:
        command += ["--onefile"]
    subprocess.run(command + [str(ROOT / "desktop/launcher.py")], check=True)


def linux(work, version):
    binary = work / "dist" / NAME
    app = work / "AppDir"
    shutil.rmtree(app, ignore_errors=True)
    (app / "usr/bin").mkdir(parents=True)
    shutil.copy2(binary, app / "usr/bin/fluidmessages-web")
    shutil.copy2(work / "icon.png", app / "fluidmessages-web.png")
    (app / "fluidmessages-web.desktop").write_text(
        "[Desktop Entry]\nType=Application\nName=FluidMessages Web\nComment=Your texts, calls, and chats from the web\n"
        "Exec=fluidmessages-web\nIcon=fluidmessages-web\nCategories=Network;Chat;\nTerminal=false\nX-Purism-FormFactor=Workstation;Mobile;\n")
    run = app / "AppRun"
    run.write_text('#!/bin/sh\nexec "$(dirname "$(readlink -f "$0")")/usr/bin/fluidmessages-web" "$@"\n')
    run.chmod(0o755)
    tool = shutil.which("appimagetool") or os.environ.get("APPIMAGETOOL")
    out = ROOT / "dist"
    # The tarball: the program, its menu entry and icon, for any Linux, unpacked anywhere (no root needed).
    tarball = out / f"FluidMessages-Web-{version}-Linux-{LINUX_ARCH[0]}.tar.gz"
    with tarfile.open(tarball, "w:gz", compresslevel=9) as archive:
        archive.add(binary, f"FluidMessages-Web-{version}/fluidmessages-web")
        archive.add(app / "fluidmessages-web.desktop", f"FluidMessages-Web-{version}/fluidmessages-web.desktop")
        archive.add(work / "icon.png", f"FluidMessages-Web-{version}/fluidmessages-web.png")
    print("Built", tarball)
    if tool:
        target = out / f"FluidMessages-Web-{version}-Linux-{LINUX_ARCH[0]}.AppImage"
        subprocess.run([tool, "--appimage-extract-and-run", str(app), str(target)], check=True, env={**os.environ, "ARCH": LINUX_ARCH[0]})
        return target
    return tarball


LINUX_ID = "io.github.Lin8x.FluidMessages"
SUMMARY = "Your phone's texts, calls, and chats on your computer"


def linux_root(work):
    """The files the .deb, .rpm and Snap install, laid out from / (also what snap/snapcraft.yaml packs)."""
    root = work / "pkg-root"
    shutil.rmtree(root, ignore_errors=True)
    files = {
        "usr/bin/fluidmessages-web": work / "dist" / NAME,
        f"usr/share/applications/{LINUX_ID}.desktop": ROOT / f"desktop/linux/{LINUX_ID}.desktop",
        f"usr/share/metainfo/{LINUX_ID}.metainfo.xml": ROOT / f"desktop/linux/{LINUX_ID}.metainfo.xml",
        f"usr/share/icons/hicolor/512x512/apps/{LINUX_ID}.png": ROOT / "server/icons/icon-512.png",
    }
    for path, source in files.items():
        (root / path).parent.mkdir(parents=True, exist_ok=True)
        shutil.copy2(source, root / path)
        (root / path).chmod(0o755 if path.startswith("usr/bin/") else 0o644)
    for folder in [root, *(p for p in root.rglob("*") if p.is_dir())]:
        folder.chmod(0o755)
    return root


def linux_deb(work, root, version):
    """A .deb for Debian and Ubuntu (22.04 and newer, or Debian 12 and newer: the app needs glibc 2.35)."""
    package = work / "deb"
    shutil.rmtree(package, ignore_errors=True)
    shutil.copytree(root, package, symlinks=True)
    size = sum(f.stat().st_size for f in package.rglob("*") if f.is_file()) // 1024
    (package / "DEBIAN").mkdir()
    (package / "DEBIAN/control").write_text(
        f"Package: fluidmessages-web\nVersion: {version}\nArchitecture: {LINUX_ARCH[1]}\nMaintainer: Lin8x <lin8x.github@gmail.com>\n"
        f"Installed-Size: {size}\nDepends: libc6 (>= 2.35)\nRecommends: openssl, xdg-utils\nSection: net\nPriority: optional\n"
        f"Homepage: https://github.com/Lin8x/FluidMessages\nDescription: {SUMMARY}\n"
        " FluidMessages Web runs on your computer and shows your Android phone's texts, calls, and chats in an app\n"
        " window. Your phone pairs with it over your own network; nothing goes through a cloud service.\n")
    target = ROOT / "dist" / f"FluidMessages-Web-{version}-Linux-{LINUX_ARCH[1]}.deb"
    subprocess.run(["dpkg-deb", "--root-owner-group", "-Zxz", "--build", str(package), str(target)], check=True)
    return target


def linux_rpm(work, root, version):
    """An .rpm for Fedora, openSUSE and others (the app needs glibc 2.35, so Fedora 36 and newer)."""
    top = work / "rpm"
    shutil.rmtree(top, ignore_errors=True)
    (top / "SPECS").mkdir(parents=True)
    listed = sorted("/" + str(p.relative_to(root)) for p in root.rglob("*") if p.is_file())
    # The app is a PyInstaller program that unpacks itself: stripping or rewriting it would break it, so rpm's
    # post-install processing is off, and so is automatic dependency scanning (it has its own libraries inside).
    (top / "SPECS/fluidmessages-web.spec").write_text(f"""%global __os_install_post %{{nil}}
%global debug_package %{{nil}}
%global _build_id_links none
Name: fluidmessages-web
Version: {version.replace('-', '_')}
Release: 1
Summary: {SUMMARY}
License: Apache-2.0
URL: https://github.com/Lin8x/FluidMessages
ExclusiveArch: {LINUX_ARCH[0]}
AutoReqProv: no
Requires: glibc >= 2.35
Recommends: openssl
Recommends: xdg-utils

%description
FluidMessages Web runs on your computer and shows your Android phone's texts, calls, and chats in an app window.
Your phone pairs with it over your own network; nothing goes through a cloud service.

%install
cp -a {root}/. %{{buildroot}}/

%files
""" + "\n".join(listed) + "\n")
    subprocess.run(["rpmbuild", "-bb", "--target", LINUX_ARCH[0], "--define", f"_topdir {top}",
                    str(top / "SPECS/fluidmessages-web.spec")], check=True)
    built = next((top / "RPMS" / LINUX_ARCH[0]).glob("fluidmessages-web-*.rpm"))
    target = ROOT / "dist" / f"FluidMessages-Web-{version}-Linux-{LINUX_ARCH[0]}.rpm"
    shutil.copy2(built, target)
    return target


def linux_packages(work, version):
    root = linux_root(work)
    built = []
    for tool, make in (("dpkg-deb", linux_deb), ("rpmbuild", linux_rpm)):
        if shutil.which(tool):
            built.append(make(work, root, version))
        else:
            print(f"Skipped the {make.__name__.removeprefix('linux_')} package: {tool} isn't installed.")
    return built


# The Microsoft Store package's identity. After reserving the app name in Partner Center (Product identity), set these
# as GitHub repository variables so they match, or the Store rejects the upload.
MSIX_NAME = os.environ.get("MSIX_IDENTITY_NAME") or "Lin8x.FluidMessagesWeb"
MSIX_PUBLISHER = os.environ.get("MSIX_PUBLISHER") or "CN=Lin8x"
MSIX_PUBLISHER_NAME = os.environ.get("MSIX_PUBLISHER_DISPLAY_NAME") or "Lin8x"
MSIX_EXE = "FluidMessagesWeb.exe"


def msix_manifest(version):
    from xml.sax.saxutils import quoteattr
    return f"""<?xml version="1.0" encoding="utf-8"?>
<Package xmlns="http://schemas.microsoft.com/appx/manifest/foundation/windows10"
  xmlns:uap="http://schemas.microsoft.com/appx/manifest/uap/windows10"
  xmlns:rescap="http://schemas.microsoft.com/appx/manifest/foundation/windows10/restrictedcapabilities"
  IgnorableNamespaces="uap rescap">
  <Identity Name={quoteattr(MSIX_NAME)} Publisher={quoteattr(MSIX_PUBLISHER)} Version="{version}.0" ProcessorArchitecture="x64"/>
  <Properties>
    <DisplayName>{NAME}</DisplayName>
    <PublisherDisplayName>{MSIX_PUBLISHER_NAME}</PublisherDisplayName>
    <Logo>Assets\\StoreLogo.png</Logo>
  </Properties>
  <Dependencies>
    <TargetDeviceFamily Name="Windows.Desktop" MinVersion="10.0.17763.0" MaxVersionTested="10.0.26100.0"/>
  </Dependencies>
  <Resources>
    <Resource Language="en-us"/>
  </Resources>
  <Applications>
    <Application Id="FluidMessagesWeb" Executable="{MSIX_EXE}" EntryPoint="Windows.FullTrustApplication">
      <uap:VisualElements DisplayName="{NAME}" Description="Your phone's texts, calls, and chats on your computer"
        BackgroundColor="transparent" Square150x150Logo="Assets\\Square150x150Logo.png" Square44x44Logo="Assets\\Square44x44Logo.png">
        <uap:DefaultTile Wide310x150Logo="Assets\\Wide310x150Logo.png"/>
      </uap:VisualElements>
    </Application>
  </Applications>
  <Capabilities>
    <rescap:Capability Name="runFullTrust"/>
  </Capabilities>
</Package>
"""


def msix_layout(work, exe, version):
    """The folder makeappx packs: the app, its manifest, and the tile and Store logos."""
    from PIL import Image
    layout = work / "msix"
    shutil.rmtree(layout, ignore_errors=True)
    (layout / "Assets").mkdir(parents=True)
    shutil.copy2(exe, layout / MSIX_EXE)
    icon = Image.open(ROOT / "server/icons/icon-512.png").convert("RGBA")
    for name, size in (("StoreLogo", 50), ("Square44x44Logo", 44), ("Square150x150Logo", 150)):
        icon.resize((size, size), Image.LANCZOS).save(layout / "Assets" / f"{name}.png")
    wide = Image.new("RGBA", (310, 150), (0, 0, 0, 0))
    wide.paste(icon.resize((120, 120), Image.LANCZOS), (95, 15))
    wide.save(layout / "Assets" / "Wide310x150Logo.png")
    (layout / "AppxManifest.xml").write_text(msix_manifest(version), encoding="utf-8")
    return layout


def makeappx():
    found = shutil.which("makeappx")
    if found:
        return found
    kits = Path(os.environ.get("PROGRAMFILES(X86)", r"C:\Program Files (x86)")) / "Windows Kits" / "10" / "bin"
    tools = sorted(kits.glob("10.*/x64/makeappx.exe"))
    if not tools:
        raise SystemExit("makeappx.exe wasn't found. Install the Windows SDK.")
    return str(tools[-1])


def windows_msix(work, exe, version):
    layout = msix_layout(work, exe, version)
    target = ROOT / "dist" / f"FluidMessages-Web-{version}-Windows.msix"
    subprocess.run([makeappx(), "pack", "/d", str(layout), "/p", str(target), "/o"], check=True)
    return target


# Never change these: Windows Installer finds the installed copy, and its parts, by them. Files in a user's profile
# need fixed component GUIDs (WiX can't make them automatically there).
MSI_APP_COMPONENT = "49706703-242E-42FC-A934-0BD9B3C4C43F"
MSI_SHORTCUT_COMPONENT = "FA527030-D3EE-447B-9879-14B19EEAAE0D"
MSI_UPGRADE_CODE = "4F759CA8-17FF-4A1E-875C-5F0DFEF8654C"


def msi_source(exe, version):
    """WiX source for a per-user .msi: no administrator, installed under %LOCALAPPDATA%\\Programs, with a Start
    menu entry. A newer .msi replaces an older one; Settings → Apps removes it. Your messages stay either way."""
    from xml.sax.saxutils import quoteattr
    numeric = ".".join((version.split("-")[0].split(".") + ["0", "0"])[:3])
    return f"""<Wix xmlns="http://wixtoolset.org/schemas/v4/wxs">
  <Package Name="{NAME}" Manufacturer="Lin8x" Version="{numeric}" UpgradeCode="{MSI_UPGRADE_CODE}" Scope="perUser" Compressed="yes">
    <MajorUpgrade DowngradeErrorMessage="A newer version of {NAME} is already installed." />
    <MediaTemplate EmbedCab="yes" CompressionLevel="high" />
    <Icon Id="app.ico" SourceFile={quoteattr(str(exe.with_name("icon.ico")))} />
    <Property Id="ARPPRODUCTICON" Value="app.ico" />
    <Property Id="ARPURLINFOABOUT" Value="https://github.com/Lin8x/FluidMessages" />
    <StandardDirectory Id="LocalAppDataFolder">
      <Directory Id="ProgramsFolder" Name="Programs">
        <Directory Id="INSTALLFOLDER" Name="{NAME}" />
      </Directory>
    </StandardDirectory>
    <Component Id="App" Directory="INSTALLFOLDER" Guid="{MSI_APP_COMPONENT}">
      <File Id="AppExe" Source={quoteattr(str(exe))} Name="{NAME}.exe" KeyPath="no" />
      <RegistryValue Root="HKCU" Key="Software\\Lin8x\\{NAME}" Name="installed" Type="integer" Value="1" KeyPath="yes" />
      <RemoveFolder Id="RemoveInstallFolder" On="uninstall" />
    </Component>
    <StandardDirectory Id="ProgramMenuFolder">
      <Component Id="StartMenu" Guid="{MSI_SHORTCUT_COMPONENT}">
        <Shortcut Id="StartMenuShortcut" Name="{NAME}" Target="[INSTALLFOLDER]{NAME}.exe" WorkingDirectory="INSTALLFOLDER" Icon="app.ico" />
        <RegistryValue Root="HKCU" Key="Software\\Lin8x\\{NAME}" Name="shortcut" Type="integer" Value="1" KeyPath="yes" />
      </Component>
    </StandardDirectory>
  </Package>
</Wix>
"""


def windows_msi(work, exe, version):
    """A per-user .msi, built with WiX (dotnet tool install --global wix). None when WiX isn't installed."""
    wix = shutil.which("wix")
    if not wix:
        print("Skipped the .msi: WiX isn't installed (dotnet tool install --global wix).")
        return None
    staged = work / "msi" / "app.exe"
    staged.parent.mkdir(parents=True, exist_ok=True)
    shutil.copy2(exe, staged)
    shutil.copy2(work / "icon.ico", staged.with_name("icon.ico"))
    source = work / "msi" / "FluidMessagesWeb.wxs"
    source.write_text(msi_source(staged, version), encoding="utf-8")
    target = ROOT / "dist" / f"FluidMessages-Web-{version}-Windows.msi"
    subprocess.run([wix, "build", str(source), "-arch", "x64", "-o", str(target)], check=True)
    target.with_suffix(".wixpdb").unlink(missing_ok=True)  # WiX's debug file, not a download
    return target


def windows_portable(exe, version):
    """The app in a .zip, to run from any folder or USB drive without installing."""
    target = ROOT / "dist" / f"FluidMessages-Web-{version}-Windows-portable.zip"
    with zipfile.ZipFile(target, "w", zipfile.ZIP_DEFLATED, compresslevel=9) as archive:
        archive.write(exe, f"{NAME}.exe")
        archive.writestr("README.txt", "Open FluidMessages Web.exe to start it. Nothing is installed; your messages are kept in "
                         "%LOCALAPPDATA%\\FluidMessages Web. Close its window to stop it.\r\n")
    return target


def main():
    parser = argparse.ArgumentParser(description=__doc__.splitlines()[0])
    parser.add_argument("--version", required=True)
    version = parser.parse_args().version
    system = platform.system()
    work = ROOT / "build" / "desktop"
    shutil.rmtree(work, ignore_errors=True)
    work.mkdir(parents=True)
    (ROOT / "dist").mkdir(exist_ok=True)
    icons(work)
    pyinstaller(work, system)
    if system == "Windows":
        target = ROOT / "dist" / f"FluidMessages-Web-{version}-Windows.exe"
        shutil.copy2(work / "dist" / f"{NAME}.exe", target)
        check = [str(target), "--check"]
        print("Built", windows_msix(work, target, version))
        print("Built", windows_portable(target, version))
        msi = windows_msi(work, target, version)
        if msi:
            print("Built", msi)
    elif system == "Darwin":
        # Apple silicon keeps the plain name (older links and the Homebrew cask use it); Intel Macs get -macOS-Intel.
        intel = platform.machine() == "x86_64"
        target = ROOT / "dist" / f"FluidMessages-Web-{version}-macOS{'-Intel' if intel else ''}.dmg"
        bundle = work / "dist" / f"{NAME}.app"
        subprocess.run(["hdiutil", "create", "-volname", NAME, "-srcfolder", str(bundle), "-ov", "-format", "UDZO", str(target)], check=True)
        check = [str(bundle / "Contents/MacOS" / NAME), "--check"]
    else:
        target = linux(work, version)
        for package in linux_packages(work, version):
            print("Built", package)
        check = [str(work / "dist" / NAME), "--check"]
    # Every build proves it can start its server and serve the web app before it's released.
    subprocess.run(check, check=True, timeout=120)
    print("Built", target)


if __name__ == "__main__":
    main()
