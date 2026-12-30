# Installing on Windows and Linux

orgami is made for macOS first. On Windows and Linux, with a 64-bit Intel or AMD processor, it is a
trial: nobody has used it there yet. Keep a copy of your Org files, and turn the dry run on for
the first start, as [Getting started](getting-started.md) says.

## With the archive

The archive holds everything, Java included. It installs nothing: orgami runs from the folder where
you unpack it.

The project page on GitHub has it, for whoever is signed in: **Actions > Systems**, then a run that
built the application, then **Artifacts**. It is kept for 7 days. GitHub puts each archive in a zip
file of its own, which you unpack first.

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

Replace or delete the folder `orgami`. Your preferences and backups are elsewhere:
[Getting started](getting-started.md) says where.

## Not in this version yet

- An installer, an entry in the menu of the applications, an icon of its own.
- A signature.
- The start is slower than on macOS, where a cache is made in advance.
- An application for ARM processors.
