param(
    [ValidateSet("single", "distributed")]
    [string]$Mode = "distributed",

    [string[]]$BaseUrls = @("http://localhost:8080"),

    [string]$ProductId = "",

    [ValidateRange(0, [int]::MaxValue)]
    [int]$Stock = 100,

    [ValidateRange(1, [int]::MaxValue)]
    [int]$Requests = 500,

    [ValidateRange(1, 512)]
    [int]$Concurrency = 50
)

$ErrorActionPreference = "Stop"

$targets = @(
    $BaseUrls |
        ForEach-Object { $_ -split "," } |
        ForEach-Object { $_.Trim() } |
        Where-Object { $_ }
)
if ($targets.Count -eq 0) {
    throw "at least one base URL is required"
}
if ($Mode -eq "single" -and $targets.Count -ne 1) {
    throw "single mode supports exactly one base URL"
}
if ([string]::IsNullOrWhiteSpace($ProductId)) {
    $ProductId = "$Mode-" + [Guid]::NewGuid().ToString("N").Substring(0, 8)
}

$path = "/api/$Mode"
$null = Invoke-RestMethod `
    -Method Post `
    -Uri "$($targets[0])$path/products/$ProductId/stock?stock=$Stock"

$results = 1..$Requests | ForEach-Object -Parallel {
    $index = $_
    $urls = $using:targets
    $target = $urls[$index % $urls.Count]
    $requestBody = @{
        requestId = "$($using:ProductId)-request-$index"
        productId = $using:ProductId
        userId = "user-$index"
        quantity = 1
    } | ConvertTo-Json -Compress

    $response = Invoke-WebRequest `
        -Method Post `
        -Uri "$target$($using:path)/orders" `
        -ContentType "application/json" `
        -Body $requestBody `
        -SkipHttpErrorCheck

    $outcome = "HTTP_$([int]$response.StatusCode)"
    if ($response.Content) {
        try {
            $payload = $response.Content | ConvertFrom-Json
            if ($payload.status) {
                $outcome = $payload.status
            }
        } catch {
            $outcome = "INVALID_JSON"
        }
    }

    [pscustomobject]@{
        Outcome = $outcome
        StatusCode = [int]$response.StatusCode
    }
} -ThrottleLimit $Concurrency

$counts = @{}
foreach ($result in $results) {
    $counts[$result.Outcome] = 1 + [int]$counts[$result.Outcome]
}

$finalStock = Invoke-RestMethod -Method Get -Uri "$($targets[0])$path/products/$ProductId/stock"
$expectedAccepted = [Math]::Min($Stock, $Requests)
$expectedSoldOut = [Math]::Max(0, $Requests - $Stock)
$expectedStock = [Math]::Max(0, $Stock - $Requests)

Write-Output "Mode: $Mode"
Write-Output "Product: $ProductId"
Write-Output "Targets: $($targets -join ', ')"
Write-Output "Requests: $Requests, concurrency: $Concurrency, initial stock: $Stock"
Write-Output ("Outcomes: " + (($counts.GetEnumerator() | Sort-Object Name | ForEach-Object {
    "$($_.Name)=$($_.Value)"
}) -join ", "))
Write-Output "Final stock: $($finalStock.stock)"

$accepted = [int]$counts["ACCEPTED"]
$soldOut = [int]$counts["SOLD_OUT"]
if ($accepted -ne $expectedAccepted -or
    $soldOut -ne $expectedSoldOut -or
    [int]$finalStock.stock -ne $expectedStock -or
    $results.Count -ne $Requests) {
    throw "Concurrency check failed"
}

Write-Output "Concurrency check passed"

