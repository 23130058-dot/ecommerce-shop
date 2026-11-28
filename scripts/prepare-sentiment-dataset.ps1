param(
    [Parameter(Mandatory = $true)]
    [string] $ArchivePath,
    [string] $OutputDirectory = (Join-Path $PSScriptRoot '..\src\main\resources\sentiment')
)

$ErrorActionPreference = 'Stop'
$resolvedArchive = (Resolve-Path -LiteralPath $ArchivePath).Path
$resolvedOutput = [System.IO.Path]::GetFullPath($OutputDirectory)
$tempDirectory = Join-Path ([System.IO.Path]::GetTempPath()) ('uit-visfd-' + [guid]::NewGuid().ToString('N'))
$resolvedTempDirectory = [System.IO.Path]::GetFullPath($tempDirectory)
$resolvedTempRoot = [System.IO.Path]::GetFullPath([System.IO.Path]::GetTempPath())
$utf8NoBom = [System.Text.UTF8Encoding]::new($false)
$polarityPattern = [regex]::new('\{([^{}#]+)#(Positive|Neutral|Negative)\}')

if (-not $resolvedTempDirectory.StartsWith($resolvedTempRoot, [System.StringComparison]::OrdinalIgnoreCase)) {
    throw 'Temporary extraction path must stay inside the system temp directory.'
}

function Convert-Split {
    param([string] $SplitName)

    $csvPath = Join-Path $tempDirectory ($SplitName + '.csv')
    $rows = Import-Csv -LiteralPath $csvPath -Encoding UTF8
    $converted = [System.Collections.Generic.List[string]]::new()
    $discardedTies = 0
    $discardedEmpty = 0

    foreach ($row in $rows) {
        $counts = @{ POSITIVE = 0; NEUTRAL = 0; NEGATIVE = 0 }
        foreach ($match in $polarityPattern.Matches([string] $row.label)) {
            $label = $match.Groups[2].Value.ToUpperInvariant()
            $counts[$label]++
        }

        $maxCount = ($counts.Values | Measure-Object -Maximum).Maximum
        if ($maxCount -eq 0) {
            $discardedEmpty++
            continue
        }

        $winners = @($counts.GetEnumerator() | Where-Object { $_.Value -eq $maxCount } | ForEach-Object { $_.Key })
        if ($winners.Count -ne 1) {
            $discardedTies++
            continue
        }

        $comment = ([string] $row.comment) -replace '[\r\n\t]+', ' '
        $comment = $comment.Trim()
        if ([string]::IsNullOrWhiteSpace($comment)) {
            $discardedEmpty++
            continue
        }

        $converted.Add($winners[0] + "`t" + $comment)
    }

    [pscustomobject]@{
        Name = $SplitName
        Rows = $rows.Count
        Kept = $converted.Count
        Ties = $discardedTies
        Empty = $discardedEmpty
        Lines = $converted.ToArray()
    }
}

try {
    New-Item -ItemType Directory -Path $tempDirectory | Out-Null
    Add-Type -AssemblyName System.IO.Compression.FileSystem
    [System.IO.Compression.ZipFile]::ExtractToDirectory($resolvedArchive, $resolvedTempDirectory)

    $train = Convert-Split 'Train'
    $dev = Convert-Split 'Dev'
    $test = Convert-Split 'Test'
    New-Item -ItemType Directory -Force -Path $resolvedOutput | Out-Null

    $trainingPath = Join-Path $resolvedOutput 'training.tsv'
    $validationPath = Join-Path $resolvedOutput 'validation.tsv'
    $evaluationPath = Join-Path $resolvedOutput 'evaluation.tsv'
    [System.IO.File]::WriteAllLines($trainingPath, @($train.Lines) + @($dev.Lines), $utf8NoBom)
    [System.IO.File]::WriteAllLines($validationPath, $dev.Lines, $utf8NoBom)
    [System.IO.File]::WriteAllLines($evaluationPath, $test.Lines, $utf8NoBom)

    [pscustomobject]@{ Split = 'Train'; RawRows = $train.Rows; Used = $train.Kept; Ties = $train.Ties; Empty = $train.Empty },
    [pscustomobject]@{ Split = 'Dev'; RawRows = $dev.Rows; Used = $dev.Kept; Ties = $dev.Ties; Empty = $dev.Empty },
    [pscustomobject]@{ Split = 'Test'; RawRows = $test.Rows; Used = $test.Kept; Ties = $test.Ties; Empty = $test.Empty } |
        Format-Table -AutoSize
} finally {
    if (Test-Path -LiteralPath $resolvedTempDirectory) {
        Remove-Item -LiteralPath $resolvedTempDirectory -Recurse -Force
    }
}
