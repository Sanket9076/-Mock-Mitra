param(
    [string]$BaseUrl = "http://localhost:8080",
    [int]$Runs = 5,
    [int]$DelaySeconds = 2
)

$ErrorActionPreference = "Stop"

$email = "consistency_test@mockmitra.local"
$password = "Consistency2026!"

try {
    Invoke-RestMethod -Method Post -Uri "$BaseUrl/users/register" -ContentType "application/json" -Body (@{
        username = "consistency_test"
        email = $email
        password = $password
    } | ConvertTo-Json) | Out-Null
} catch {
    # Ignore if user already exists
}

$login = Invoke-RestMethod -Method Post -Uri "$BaseUrl/users/login" -ContentType "application/json" -Body (@{
    email = $email
    password = $password
} | ConvertTo-Json)

$headers = @{ Authorization = "Bearer $($login.token)" }

$payload = @{
    question = "Explain the N+1 Select Problem in JPA and how to solve it."
    answer = "The N+1 select problem occurs when JPA runs 1 query to load N parent entities and then executes N extra queries to lazily fetch a related association per parent. You can solve it using JOIN FETCH in JPQL, @EntityGraph, or @BatchSize to batch lazy queries."
} | ConvertTo-Json

$scores = @()
$comm = @()
$depth = @()
$correct = @()
$conf = @()

Write-Host "Running $Runs consistency evaluations against $BaseUrl ..."
for ($i = 1; $i -le $Runs; $i++) {
    $res = $null
    for ($attempt = 1; $attempt -le 4; $attempt++) {
        try {
            $res = Invoke-RestMethod -Method Post -Uri "$BaseUrl/api/interview/evaluate-answer" -Headers $headers -ContentType "application/json" -Body $payload -TimeoutSec 45
            break
        } catch {
            $errBody = ""
            if ($_.Exception.Response) {
                $sr = New-Object System.IO.StreamReader($_.Exception.Response.GetResponseStream())
                $errBody = $sr.ReadToEnd()
            }
            if ($attempt -lt 4) {
                Write-Host "Run $i transient error (attempt $attempt): $errBody — retrying in 5s..."
                Start-Sleep -Seconds 5
            } else {
                Write-Host "Run $i failed after retries: $errBody"
                throw
            }
        }
    }
    $scores += [double]$res.score
    $comm += [double]$res.metrics.communication
    $depth += [double]$res.metrics.technical_depth
    $correct += [double]$res.metrics.correctness
    $conf += [double]$res.metrics.confidence
    Write-Host ("Run {0}: overall={1}, comm={2}, depth={3}, correctness={4}, conf={5}" -f $i, $res.score, $res.metrics.communication, $res.metrics.technical_depth, $res.metrics.correctness, $res.metrics.confidence)
    if ($i -lt $Runs -and $DelaySeconds -gt 0) {
        Start-Sleep -Seconds $DelaySeconds
    }
}

function Get-Stats([double[]]$Values, [string]$Name) {
    $mean = ($Values | Measure-Object -Average).Average
    $min = ($Values | Measure-Object -Minimum).Minimum
    $max = ($Values | Measure-Object -Maximum).Maximum
    $sqSum = 0.0
    foreach ($v in $Values) {
        $sqSum += [math]::Pow(($v - $mean), 2)
    }
    $variance = $sqSum / $Values.Count
    $stdDev = [math]::Sqrt($variance)
    [PSCustomObject]@{
        Metric   = $Name
        Min      = [math]::Round($min, 2)
        Max      = [math]::Round($max, 2)
        Mean     = [math]::Round($mean, 2)
        Variance = [math]::Round($variance, 2)
        StdDev   = [math]::Round($stdDev, 2)
    }
}

$table = @(
    (Get-Stats $scores "overall"),
    (Get-Stats $comm "communication"),
    (Get-Stats $depth "technical_depth"),
    (Get-Stats $correct "correctness"),
    (Get-Stats $conf "confidence")
)

$table | Format-Table -AutoSize
