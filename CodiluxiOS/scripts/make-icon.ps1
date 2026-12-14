Add-Type -AssemblyName System.Drawing

$root = Split-Path -Parent $PSScriptRoot
$assetDir = Join-Path $root "Codilux\Resources\Assets.xcassets\AppIcon.appiconset"
New-Item -ItemType Directory -Force -Path $assetDir | Out-Null

$size = 1024
$bmp = New-Object System.Drawing.Bitmap($size, $size)
$g = [System.Drawing.Graphics]::FromImage($bmp)
$g.SmoothingMode = [System.Drawing.Drawing2D.SmoothingMode]::AntiAlias
$g.TextRenderingHint = [System.Drawing.Text.TextRenderingHint]::AntiAliasGridFit
$g.InterpolationMode = [System.Drawing.Drawing2D.InterpolationMode]::HighQualityBicubic
$g.PixelOffsetMode = [System.Drawing.Drawing2D.PixelOffsetMode]::HighQuality

$rect = New-Object System.Drawing.Rectangle(0, 0, $size, $size)
$bg = New-Object System.Drawing.Drawing2D.LinearGradientBrush(
    $rect,
    [System.Drawing.Color]::FromArgb(255, 22, 22, 32),
    [System.Drawing.Color]::FromArgb(255, 8, 8, 10),
    55
)
$g.FillRectangle($bg, $rect)

# Quầng mực tím
$glowPath = New-Object System.Drawing.Drawing2D.GraphicsPath
$glowPath.AddEllipse(90, 180, 820, 820)
$glow = New-Object System.Drawing.Drawing2D.PathGradientBrush($glowPath)
$glow.CenterColor = [System.Drawing.Color]::FromArgb(215, 108, 92, 231)
$glow.SurroundColors = @([System.Drawing.Color]::FromArgb(0, 108, 92, 231))
$g.FillEllipse($glow, 90, 180, 820, 820)

# Quầng mint
$mintPath = New-Object System.Drawing.Drawing2D.GraphicsPath
$mintPath.AddEllipse(640, 80, 360, 360)
$mint = New-Object System.Drawing.Drawing2D.PathGradientBrush($mintPath)
$mint.CenterColor = [System.Drawing.Color]::FromArgb(150, 79, 216, 200)
$mint.SurroundColors = @([System.Drawing.Color]::FromArgb(0, 79, 216, 200))
$g.FillEllipse($mint, 640, 80, 360, 360)

function New-RoundedRectPath([float]$x, [float]$y, [float]$w, [float]$h, [float]$r) {
    $p = New-Object System.Drawing.Drawing2D.GraphicsPath
    $d = $r * 2
    $p.AddArc($x, $y, $d, $d, 180, 90)
    $p.AddArc($x + $w - $d, $y, $d, $d, 270, 90)
    $p.AddArc($x + $w - $d, $y + $h - $d, $d, $d, 0, 90)
    $p.AddArc($x, $y + $h - $d, $d, $d, 90, 90)
    $p.CloseFigure()
    return $p
}

# Tấm kính
$panel = New-RoundedRectPath 132 132 760 760 190
$glassBrush = New-Object System.Drawing.Drawing2D.LinearGradientBrush(
    (New-Object System.Drawing.Rectangle(132, 132, 760, 760)),
    [System.Drawing.Color]::FromArgb(120, 255, 255, 255),
    [System.Drawing.Color]::FromArgb(18, 255, 255, 255),
    55
)
$g.FillPath($glassBrush, $panel)

$rimPen = New-Object System.Drawing.Pen([System.Drawing.Color]::FromArgb(150, 255, 255, 255), 3)
$g.DrawPath($rimPen, $panel)

$innerPen = New-Object System.Drawing.Pen([System.Drawing.Color]::FromArgb(38, 255, 255, 255), 1.5)
$innerPanel = New-RoundedRectPath 160 160 704 704 165
$g.DrawPath($innerPen, $innerPanel)

# Chữ C serif
$font = New-Object System.Drawing.Font("Georgia", 540, [System.Drawing.FontStyle]::Bold, [System.Drawing.GraphicsUnit]::Pixel)
$format = New-Object System.Drawing.StringFormat
$format.Alignment = [System.Drawing.StringAlignment]::Center
$format.LineAlignment = [System.Drawing.StringAlignment]::Center
$ink = New-Object System.Drawing.SolidBrush([System.Drawing.Color]::FromArgb(255, 243, 240, 232))
$g.DrawString("C", $font, $ink, (New-Object System.Drawing.RectangleF(132, 150, 760, 760)), $format)

# Giọt mực mint
$dropBrush = New-Object System.Drawing.SolidBrush([System.Drawing.Color]::FromArgb(255, 79, 216, 200))
$g.FillEllipse($dropBrush, 726, 704, 48, 48)
$dropRim = New-Object System.Drawing.Pen([System.Drawing.Color]::FromArgb(180, 255, 255, 255), 2)
$g.DrawEllipse($dropRim, 726, 704, 48, 48)

$out = Join-Path $assetDir "AppIcon-1024.png"
$bmp.Save($out, [System.Drawing.Imaging.ImageFormat]::Png)
$g.Dispose()
$bmp.Dispose()
Write-Output "Wrote $out"
