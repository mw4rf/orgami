# Prints what an .msi file says of itself: some properties, then the name of each shortcut that it
# makes, one "name=value" on a line. Opens the file for reading and installs nothing.
param([Parameter(Mandatory = $true)][string]$Package)
$ErrorActionPreference = 'Stop'

# The objects of Windows Installer have no type information, so their members are called by name.
function Invoke-Member($Object, [string]$Name, [string]$Kind, [object[]]$Arguments) {
    return $Object.GetType().InvokeMember($Name, $Kind, $null, $Object, $Arguments)
}

function Write-Rows($Database, [string]$Query, [scriptblock]$Format) {
    $view = Invoke-Member $Database 'OpenView' 'InvokeMethod' @($Query)
    Invoke-Member $view 'Execute' 'InvokeMethod' $null | Out-Null
    while ($null -ne ($row = Invoke-Member $view 'Fetch' 'InvokeMethod' $null)) {
        & $Format $row
    }
    Invoke-Member $view 'Close' 'InvokeMethod' $null | Out-Null
}

$installer = New-Object -ComObject WindowsInstaller.Installer
# 0: for reading.
$database = Invoke-Member $installer 'OpenDatabase' 'InvokeMethod' @($Package, 0)

Write-Rows $database 'SELECT `Property`, `Value` FROM `Property`' {
    param($row)
    $name = Invoke-Member $row 'StringData' 'GetProperty' @(1)
    if ($name -in 'ProductName', 'ProductVersion', 'Manufacturer', 'UpgradeCode') {
        "$name=$(Invoke-Member $row 'StringData' 'GetProperty' @(2))"
    }
}
Write-Rows $database 'SELECT `Name` FROM `Shortcut`' {
    param($row)
    "Shortcut=$(Invoke-Member $row 'StringData' 'GetProperty' @(1))"
}
