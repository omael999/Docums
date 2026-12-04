// Valida con el Open XML SDK de Microsoft los documentos que genera DocuFusion.
// Uso: dotnet run -- pares.txt   (cada línea: editado|original1,original2)
// Sólo cuentan los errores NUEVOS (los que no estaban ya en los originales).
using DocumentFormat.OpenXml;
using DocumentFormat.OpenXml.Packaging;
using DocumentFormat.OpenXml.Validation;

var list = Path.GetFullPath(args[0]);
var dir = Path.GetDirectoryName(list)!;
int failed = 0;
foreach (var line in File.ReadAllLines(list))
{
    if (string.IsNullOrWhiteSpace(line)) continue;
    var parts = line.Split('|');
    var edited = Path.Combine(dir, parts[0]);
    var originals = parts.Length > 1 ? parts[1].Split(',', StringSplitOptions.RemoveEmptyEntries) : Array.Empty<string>();
    var baseline = new HashSet<string>();
    foreach (var o in originals) foreach (var e in Validate(Path.Combine(dir, o))) baseline.Add(Key(e));
    List<ValidationErrorInfo> errors;
    try { errors = Validate(edited).Where(e => !baseline.Contains(Key(e))).ToList(); }
    catch (Exception ex) { Console.WriteLine($"✗ {parts[0]}: no se puede abrir ({ex.Message})"); failed++; continue; }
    Console.WriteLine(errors.Count == 0 ? $"✓ {parts[0]}: sin errores nuevos" : $"✗ {parts[0]}: {errors.Count} errores nuevos");
    foreach (var e in errors.Take(30))
        Console.WriteLine($"    [{e.ErrorType}] {e.Description}\n      en {e.Part?.Uri} {e.Path?.XPath}");
    if (errors.Count > 0) failed++;
}
return failed == 0 ? 0 : 1;

static List<ValidationErrorInfo> Validate(string path)
{
    using OpenXmlPackage doc = Path.GetExtension(path).ToLowerInvariant() switch
    {
        ".docx" => WordprocessingDocument.Open(path, false),
        ".xlsx" => SpreadsheetDocument.Open(path, false),
        ".pptx" => PresentationDocument.Open(path, false),
        _ => throw new ArgumentException("Tipo no soportado: " + path),
    };
    return new OpenXmlValidator(FileFormatVersions.Microsoft365).Validate(doc).ToList();
}

static string Key(ValidationErrorInfo e) => e.Id + "|" + e.Description;
