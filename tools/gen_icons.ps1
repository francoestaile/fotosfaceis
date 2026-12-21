# Gera os PNGs de fallback do ícone (mipmaps) a partir do mesmo desenho vetorial.
# Uso: powershell -ExecutionPolicy Bypass -File tools\gen_icons.ps1
Add-Type -AssemblyName System.Drawing
$root = Split-Path -Parent $PSScriptRoot
$res = Join-Path $root 'app\src\main\res'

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

function Draw-Icon([string]$path, [int]$size, [bool]$round) {
    $bmp = New-Object System.Drawing.Bitmap($size, $size, [System.Drawing.Imaging.PixelFormat]::Format32bppArgb)
    $g = [System.Drawing.Graphics]::FromImage($bmp)
    $g.SmoothingMode = [System.Drawing.Drawing2D.SmoothingMode]::AntiAlias
    $g.PixelOffsetMode = [System.Drawing.Drawing2D.PixelOffsetMode]::HighQuality
    $g.Clear([System.Drawing.Color]::Transparent)
    $s = $size / 108.0
    $g.ScaleTransform($s, $s)

    # area de recorte (quadrado arredondado ou circulo)
    $clip = New-Object System.Drawing.Drawing2D.GraphicsPath
    if ($round) { $clip.AddEllipse(0, 0, 108, 108) } else { $clip = New-RoundedRectPath 0 0 108 108 24 }
    $g.SetClip($clip)

    # fundo em gradiente
    $rect = New-Object System.Drawing.RectangleF(0, 0, 108, 108)
    $bg = New-Object System.Drawing.Drawing2D.LinearGradientBrush($rect, [System.Drawing.Color]::FromArgb(255, 7, 11, 22), [System.Drawing.Color]::FromArgb(255, 13, 16, 24), 45.0)
    $blend = New-Object System.Drawing.Drawing2D.ColorBlend(3)
    $blend.Colors = @([System.Drawing.Color]::FromArgb(255, 7, 11, 22), [System.Drawing.Color]::FromArgb(255, 22, 34, 60), [System.Drawing.Color]::FromArgb(255, 13, 16, 24))
    $blend.Positions = @(0.0, 0.55, 1.0)
    $bg.InterpolationColors = $blend
    $g.FillRectangle($bg, $rect)

    # brilho frio inferior esquerdo
    $pgb = New-Object System.Drawing.Drawing2D.PathGradientBrush($clip)
    $pgb.CenterPoint = New-Object System.Drawing.PointF(18, 94)
    $pgb.CenterColor = [System.Drawing.Color]::FromArgb(80, 42, 92, 255)
    $pgb.SurroundColors = @([System.Drawing.Color]::FromArgb(0, 42, 92, 255))
    $g.FillPath($pgb, $clip)

    # brilho quente do flash
    $pgw = New-Object System.Drawing.Drawing2D.PathGradientBrush($clip)
    $pgw.CenterPoint = New-Object System.Drawing.PointF(76, 25)
    $pgw.CenterColor = [System.Drawing.Color]::FromArgb(150, 255, 179, 0)
    $pgw.SurroundColors = @([System.Drawing.Color]::FromArgb(0, 255, 138, 0))
    $g.FillPath($pgw, $clip)

    # pontinhos
    $dot = New-Object System.Drawing.SolidBrush([System.Drawing.Color]::FromArgb(34, 255, 255, 255))
    $g.FillEllipse($dot, 17 - 1.1, 24 - 1.1, 2.2, 2.2)
    $g.FillEllipse($dot, 90 - 1.4, 84 - 1.4, 2.8, 2.8)

    $orangePalm = New-Object System.Drawing.SolidBrush([System.Drawing.Color]::FromArgb(255, 227, 160, 116))
    $skin = New-Object System.Drawing.SolidBrush([System.Drawing.Color]::FromArgb(255, 244, 181, 141))
    $phone = New-Object System.Drawing.SolidBrush([System.Drawing.Color]::FromArgb(255, 238, 243, 255))
    $white = New-Object System.Drawing.SolidBrush([System.Drawing.Color]::FromArgb(242, 255, 255, 255))
    $dark = New-Object System.Drawing.SolidBrush([System.Drawing.Color]::FromArgb(255, 43, 49, 66))
    $star = New-Object System.Drawing.SolidBrush([System.Drawing.Color]::FromArgb(255, 255, 233, 168))
    $starCore = New-Object System.Drawing.SolidBrush([System.Drawing.Color]::FromArgb(255, 255, 248, 220))
    $spark = New-Object System.Drawing.SolidBrush([System.Drawing.Color]::FromArgb(255, 255, 209, 102))
    $amber = New-Object System.Drawing.SolidBrush([System.Drawing.Color]::FromArgb(217, 255, 179, 0))
    $shade = New-Object System.Drawing.SolidBrush([System.Drawing.Color]::FromArgb(90, 208, 138, 94))

    # palma (atras do celular)
    $palm = New-Object System.Drawing.Drawing2D.GraphicsPath
    $palm.AddBezier(30, 71, 34, 67, 40, 66, 46, 67)
    $palm.AddLine(46, 67, 50, 80)
    $palm.AddBezier(50, 80, 45, 84, 38, 85, 32, 83)
    $palm.AddBezier(32, 83, 27.5, 81, 27, 75.5, 30, 71)
    $palm.CloseFigure()
    $g.FillPath($orangePalm, $palm)

    # corpo do celular
    $pp = New-RoundedRectPath 41 29 28 45 7
    $g.FillPath($phone, $pp)

    # tela
    $sp = New-RoundedRectPath 44 35 22 33.5 3.5
    $scrRect = New-Object System.Drawing.RectangleF(44, 35, 22, 34)
    $scr = New-Object System.Drawing.Drawing2D.LinearGradientBrush($scrRect, [System.Drawing.Color]::FromArgb(255, 47, 107, 255), [System.Drawing.Color]::FromArgb(255, 155, 232, 255), 70.0)
    $g.FillPath($scr, $sp)

    # silhueta selfie (recortada na tela)
    $st = $g.Save()
    $g.SetClip($sp, [System.Drawing.Drawing2D.CombineMode]::Intersect)
    $g.FillEllipse($white, 55 - 5.5, 47.5 - 5.5, 11, 11)
    $sh = New-Object System.Drawing.Drawing2D.GraphicsPath
    $sh.AddBezier(45.5, 65, 45.5, 58, 50, 54.8, 55, 54.8)
    $sh.AddBezier(55, 54.8, 60, 54.8, 64.5, 58, 64.5, 65)
    $sh.CloseFigure()
    $g.FillPath($white, $sh)
    $g.Restore($st)

    # camera frontal
    $g.FillEllipse($dark, 55 - 1.15, 32.2 - 1.15, 2.3, 2.3)

    # dedos
    foreach ($fy in @(52.5, 59, 65.5)) {
        $fp = New-RoundedRectPath 36.8 $fy 12.4 5.4 2.7
        $g.FillPath($skin, $fp)
    }

    # polegar
    $th = New-Object System.Drawing.Drawing2D.GraphicsPath
    $th.AddBezier(49, 68, 53, 64.5, 61, 64.5, 66, 67.5)
    $th.AddBezier(66, 67.5, 69, 69.5, 69, 73, 66, 75)
    $th.AddBezier(66, 75, 61, 77.5, 53, 77.5, 47, 75.5)
    $th.CloseFigure()
    $g.FillPath($skin, $th)
    $sd = New-Object System.Drawing.Drawing2D.GraphicsPath
    $sd.AddBezier(52, 73.4, 56, 74.4, 61, 74.4, 65, 72.8)
    $sd.AddBezier(65, 72.8, 65.8, 73, 66.2, 73.6, 66, 74.2)
    $sd.AddBezier(66, 74.2, 61, 76.8, 54, 76.8, 48.5, 75.2)
    $sd.CloseFigure()
    $g.FillPath($shade, $sd)

    # pulso
    $wr = New-Object System.Drawing.Drawing2D.GraphicsPath
    $wr.AddBezier(33, 82, 36, 80, 42, 79, 47, 80)
    $wr.AddLine(47, 80, 49, 87)
    $wr.AddBezier(49, 87, 43, 89, 36, 89, 31, 86.5)
    $wr.CloseFigure()
    $g.FillPath($orangePalm, $wr)

    # halo do flash + estrela
    $halo = New-Object System.Drawing.Drawing2D.GraphicsPath
    $halo.AddEllipse(74 - 13, 25 - 13, 26, 26)
    $pgf = New-Object System.Drawing.Drawing2D.PathGradientBrush($halo)
    $pgf.CenterPoint = New-Object System.Drawing.PointF(74, 25)
    $pgf.CenterColor = [System.Drawing.Color]::FromArgb(140, 255, 209, 102)
    $pgf.SurroundColors = @([System.Drawing.Color]::FromArgb(0, 255, 179, 0))
    $g.FillPath($pgf, $halo)
    $pts = @(
        (New-Object System.Drawing.PointF(74, 13)), (New-Object System.Drawing.PointF(76.3, 22.7)),
        (New-Object System.Drawing.PointF(86, 25)), (New-Object System.Drawing.PointF(76.3, 27.3)),
        (New-Object System.Drawing.PointF(74, 37)), (New-Object System.Drawing.PointF(71.7, 27.3)),
        (New-Object System.Drawing.PointF(62, 25)), (New-Object System.Drawing.PointF(71.7, 22.7))
    )
    $g.FillPolygon($star, [System.Drawing.PointF[]]$pts)
    $g.FillEllipse($starCore, 74 - 2.3, 25 - 2.3, 4.6, 4.6)
    $g.FillEllipse($spark, 84.5 - 1.5, 15.5 - 1.5, 3, 3)
    $g.FillEllipse($spark, 63.5 - 1.1, 14.5 - 1.1, 2.2, 2.2)
    $g.FillEllipse($amber, 85.5 - 1.1, 36.5 - 1.1, 2.2, 2.2)

    $g.ResetTransform()
    $bmp.Save($path, [System.Drawing.Imaging.ImageFormat]::Png)
    $g.Dispose(); $bmp.Dispose()
}

$dens = @(@('mdpi', 48), @('hdpi', 72), @('xhdpi', 96), @('xxhdpi', 144), @('xxxhdpi', 192))
foreach ($d in $dens) {
    $dir = Join-Path $res ("mipmap-" + $d[0])
    New-Item -ItemType Directory -Force $dir | Out-Null
    Draw-Icon (Join-Path $dir 'ic_launcher.png') ([int]$d[1]) $false
    Draw-Icon (Join-Path $dir 'ic_launcher_round.png') ([int]$d[1]) $true
    Write-Output ("gerado mipmap-" + $d[0] + " (" + $d[1] + "px)")
}
