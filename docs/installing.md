# Installing on Windows and Linux

orgami is made for macOS first. On Windows and Linux, with a 64-bit Intel or AMD processor, it is a
trial: nobody has used it there yet. Keep a copy of your Org files, and turn the dry run on for
the first start, as [Getting started](getting-started.md) says.

There is an installer, which adds orgami to the menu of the applications, and an archive, which you
only unpack. Both hold everything, Java included.

The project page on GitHub has them, for whoever is signed in: **Actions > Systems**, then a run that
built the application, then **Artifacts**. They are kept for 7 days. GitHub puts them in a zip file,
which you unpack first.

None of them is signed: your system cannot tell you who made them. Install only what you took from the
place above.

## With the installer

On Windows, open `orgami-<version>.msi`. It installs orgami for you alone, without the rights of an
administrator, and adds it to the Start menu. As the file is not signed, Windows may say that it
protected your PC: **More info > Run anyway** goes on.

On Debian 13, Ubuntu 24.04 or later:

```
sudo apt install ./orgami_<version>_amd64.deb
```

`apt` also installs what orgami needs. It does not mention that the file is not signed: it does not check
a file that you give it. Older systems name some libraries otherwise, and `apt` then says that a
dependency cannot be installed: use the archive.

On Fedora, and other systems with `.rpm` packages:

```
sudo dnf install ./orgami-<version>-1.x86_64.rpm
```

From Fedora 45 on, the system refuses packages without a signature unless you allow it. Rather than turn
that check off, use the archive.

On Linux orgami is installed in `/opt/orgami`, and has an entry in the menu under Office. To start it from
a terminal: `/opt/orgami/bin/orgami`. Your `.org` files still open with the program that you chose for them.

## With the archive

orgami runs from the folder where you unpack it.

On Windows:

1. Unpack `orgami-<version>-windows-x64.zip` with **Extract All…**. Do not start orgami inside the zip
   file.
2. Open the folder `orgami` and start `orgami.exe`.
3. The application is not signed, so Windows may say that it protected your PC. **More info > Run
   anyway** starts it. Do this only with an archive that you took from the place above.

On Linux:

```
tar xzf orgami-<version>-linux-x64.tar.gz
./orgami/bin/orgami
```

It needs GTK 3 and Pango, which most desktops have. On a Debian or Ubuntu without them, install
`libgtk-3-0` and `libpango-1.0-0`.

## From the source code

You need a JDK 25 and a checkout of the source code. Start `og.cmd run` on Windows, `./og run` on Linux.
The first start downloads the libraries. `og.cmd package` and `./og package` build the archive above.

## To update or remove

Quit orgami first. A newer installer replaces the installed version. To remove it: **Settings > Apps** on
Windows, `sudo apt remove orgami` or `sudo dnf remove orgami` on Linux. With the archive, replace or delete
the folder `orgami`.

Your preferences and backups are elsewhere, and stay: [Getting started](getting-started.md) says where.

## Not in this version yet

- A signature.
- The start is slower than on macOS, where a cache is made in advance.
- An application for ARM processors.
