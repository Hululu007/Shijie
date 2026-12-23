<#
.SYNOPSIS
  生成插件市场用的组件图标（纯色圆角方块 + 白色线性符号），输出 <id>.png。

.DESCRIPTION
  市场目录里的 icon 字段需要 HTTP(S) 链接，宿主只负责按地址取图。这里用 GDI+
  本地绘图，不依赖外部素材，颜色与符号按组件类型固定，重跑结果一致。

.EXAMPLE
  pwsh tools/make-market-icons.ps1 -Output H:\Koreplay-market\icons
#>
[CmdletBinding()]
param(
    [string]$Output = "icons",
    [int]$Size = 256
)

$ErrorActionPreference = "Stop"
Add-Type -AssemblyName System.Drawing

if (-not (Test-Path -LiteralPath $Output)) { New-Item -ItemType Directory -Force -Path $Output | Out-Null }

# 组件标识 → 背景色 + 符号。颜色沿用市场里各分类的既有色调。
$icons = [ordered]@{
    "host"         = @{ color = "#2563EB"; glyph = "phone" }
    "ui"           = @{ color = "#7C3AED"; glyph = "grid" }
    "media3"       = @{ color = "#0D9488"; glyph = "play" }
    "ijk"          = @{ color = "#DC2626"; glyph = "film" }
    "python"       = @{ color = "#EA580C"; glyph = "terminal" }
    "node"         = @{ color = "#16A34A"; glyph = "hexagon" }
    "quickjs"      = @{ color = "#D97706"; glyph = "bolt" }
    "java"         = @{ color = "#334155"; glyph = "cup" }
    "demo"         = @{ color = "#DB2777"; glyph = "flask" }
    "zhuiju"       = @{ color = "#BE123C"; glyph = "clapper" }
    "nodeprojects" = @{ color = "#0891B2"; glyph = "folder" }
    "webpages"     = @{ color = "#4F46E5"; glyph = "globe" }
}

function New-RoundedRect([single]$x, [single]$y, [single]$w, [single]$h, [single]$r) {
    $path = New-Object System.Drawing.Drawing2D.GraphicsPath
    $d = $r * 2
    $path.AddArc($x, $y, $d, $d, 180, 90)
    $path.AddArc($x + $w - $d, $y, $d, $d, 270, 90)
    $path.AddArc($x + $w - $d, $y + $h - $d, $d, $d, 0, 90)
    $path.AddArc($x, $y + $h - $d, $d, $d, 90, 90)
    $path.CloseFigure()
    return $path
}

function New-Icon([string]$glyph, [string]$colorHex, [string]$path) {
    $bmp = New-Object System.Drawing.Bitmap $Size, $Size
    $bmp.SetResolution(72, 72)
    $g = [System.Drawing.Graphics]::FromImage($bmp)
    $g.SmoothingMode = [System.Drawing.Drawing2D.SmoothingMode]::AntiAlias
    $g.Clear([System.Drawing.Color]::Transparent)

    $bg = [System.Drawing.ColorTranslator]::FromHtml($colorHex)
    $body = New-RoundedRect 0 0 $Size $Size ($Size * 0.22)
    $brush = New-Object System.Drawing.SolidBrush $bg
    $g.FillPath($brush, $body)

    # 符号统一画在 256 坐标系下，再按 Size 缩放
    $scale = $Size / 256.0
    $g.ScaleTransform($scale, $scale)
    $pen = New-Object System.Drawing.Pen ([System.Drawing.Color]::White), 12
    $pen.LineJoin = [System.Drawing.Drawing2D.LineJoin]::Round
    $pen.StartCap = [System.Drawing.Drawing2D.LineCap]::Round
    $pen.EndCap = [System.Drawing.Drawing2D.LineCap]::Round
    $white = New-Object System.Drawing.SolidBrush ([System.Drawing.Color]::White)
    $thin = New-Object System.Drawing.Pen ([System.Drawing.Color]::White), 8
    $thin.LineJoin = [System.Drawing.Drawing2D.LineJoin]::Round

    switch ($glyph) {
        "phone" {
            $g.DrawPath($pen, (New-RoundedRect 90 52 76 152 16))
            $g.DrawLine($pen, 128, 100, 128, 156)
            $g.DrawLines($pen, [System.Drawing.PointF[]]@((New-Object System.Drawing.PointF 108,138), (New-Object System.Drawing.PointF 128,158), (New-Object System.Drawing.PointF 148,138)))
        }
        "grid" {
            foreach ($pos in @(@(70, 70), @(140, 70), @(70, 140), @(140, 140))) {
                $g.DrawPath($pen, (New-RoundedRect $pos[0] $pos[1] 46 46 10))
            }
        }
        "play" {
            $g.FillPolygon($white, [System.Drawing.PointF[]]@(
                    (New-Object System.Drawing.PointF 100,76),
                    (New-Object System.Drawing.PointF 100,180),
                    (New-Object System.Drawing.PointF 184,128)))
        }
        "film" {
            $g.DrawPath($pen, (New-RoundedRect 64 88 128 80 10))
            foreach ($y in @(100, 146)) {
                foreach ($x in @(78, 116, 154)) { $g.FillRectangle($white, $x, $y, 24, 10) }
            }
        }
        "terminal" {
            $g.DrawPath($pen, (New-RoundedRect 56 72 144 112 16))
            $g.DrawLines($pen, [System.Drawing.PointF[]]@((New-Object System.Drawing.PointF 92,112), (New-Object System.Drawing.PointF 118,136), (New-Object System.Drawing.PointF 92,160)))
            $g.DrawLine($pen, 136, 160, 168, 160)
        }
        "hexagon" {
            $pts = New-Object System.Drawing.PointF[] 6
            for ($i = 0; $i -lt 6; $i++) {
                $a = [Math]::PI / 180 * (60 * $i - 90)
                $pts[$i] = New-Object System.Drawing.PointF ([single](128 + 60 * [Math]::Cos($a))), ([single](128 + 60 * [Math]::Sin($a)))
            }
            $g.DrawPolygon($pen, $pts)
        }
        "bolt" {
            $g.FillPolygon($white, [System.Drawing.PointF[]]@(
                    (New-Object System.Drawing.PointF 146,58),
                    (New-Object System.Drawing.PointF 92,140),
                    (New-Object System.Drawing.PointF 124,140),
                    (New-Object System.Drawing.PointF 110,198),
                    (New-Object System.Drawing.PointF 166,114),
                    (New-Object System.Drawing.PointF 132,114)))
        }
        "cup" {
            $g.DrawPath($pen, (New-RoundedRect 72 96 84 88 14))
            $g.DrawArc($pen, 148, 112, 56, 56, -70, 150)
            $g.DrawLine($thin, 72, 200, 168, 200)
            foreach ($x in @(96, 120, 144)) { $g.DrawLine($thin, $x, 62, $x - 6, 84) }
        }
        "flask" {
            $g.DrawLine($pen, 108, 62, 108, 104)
            $g.DrawLine($pen, 148, 62, 148, 104)
            $g.DrawLines($pen, [System.Drawing.PointF[]]@(
                    (New-Object System.Drawing.PointF 108,104),
                    (New-Object System.Drawing.PointF 74,180),
                    (New-Object System.Drawing.PointF 182,180),
                    (New-Object System.Drawing.PointF 148,104)))
            $g.FillRectangle($white, 88, 152, 80, 10)
        }
        "clapper" {
            $g.DrawPath($pen, (New-RoundedRect 66 116 124 76 10))
            $g.DrawPolygon($pen, [System.Drawing.PointF[]]@(
                    (New-Object System.Drawing.PointF 66,116),
                    (New-Object System.Drawing.PointF 82,74),
                    (New-Object System.Drawing.PointF 200,74),
                    (New-Object System.Drawing.PointF 184,116)))
            $g.DrawLine($thin, 100, 78, 108, 112)
            $g.DrawLine($thin, 140, 78, 148, 112)
            $g.DrawLine($thin, 180, 78, 188, 112)
        }
        "folder" {
            $g.DrawLines($pen, [System.Drawing.PointF[]]@(
                    (New-Object System.Drawing.PointF 60,164),
                    (New-Object System.Drawing.PointF 60,92),
                    (New-Object System.Drawing.PointF 108,92),
                    (New-Object System.Drawing.PointF 122,110),
                    (New-Object System.Drawing.PointF 196,110),
                    (New-Object System.Drawing.PointF 196,164),
                    (New-Object System.Drawing.PointF 60,164)))
            $g.DrawLine($pen, 60, 132, 196, 132)
            $g.FillEllipse($white, 92, 138, 16, 16)
            $g.FillEllipse($white, 148, 138, 16, 16)
            $g.DrawLine($thin, 108, 146, 148, 146)
        }
        "globe" {
            $g.DrawEllipse($pen, 68, 68, 120, 120)
            $g.DrawEllipse($pen, 104, 68, 48, 120)
            $g.DrawLine($pen, 68, 128, 188, 128)
            $g.DrawLine($pen, 80, 96, 176, 96)
            $g.DrawLine($pen, 80, 160, 176, 160)
        }
    }

    $pen.Dispose(); $thin.Dispose(); $white.Dispose(); $brush.Dispose(); $body.Dispose()
    $g.Dispose()
    $bmp.Save($path, [System.Drawing.Imaging.ImageFormat]::Png)
    $bmp.Dispose()
}

foreach ($id in $icons.Keys) {
    $file = Join-Path $Output "$id.png"
    New-Icon $icons[$id].glyph $icons[$id].color $file
    Write-Host ("{0,-14} {1,7:N0} B  {2}" -f $id, (Get-Item -LiteralPath $file).Length, $file)
}
Write-Host "共生成 $($icons.Count) 个图标。"
