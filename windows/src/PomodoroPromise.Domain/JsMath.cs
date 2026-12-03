using System.Globalization;

namespace PomodoroPromise.Domain;

/// <summary>
/// JS 数值语义对齐。
/// 关键点：JavaScript 的 Math.round(x) 等价于 floor(x + 0.5)（向 +∞ 取整），
/// 与 C# Math.Round 的默认「银行家舍入」不同，必须显式实现，否则 parity 会不一致。
/// </summary>
public static class JsMath
{
    /// <summary>等价于 JavaScript 的 Math.round(x)。</summary>
    public static double Round(double x)
    {
        return Math.Floor(x + 0.5);
    }

    /// <summary>等价于 JavaScript 的 Math.round(x) 后转整数。</summary>
    public static int RoundToInt(double x)
    {
        return (int)Round(x);
    }

    /// <summary>等价于 JavaScript 的 String(number)（含 .0 去掉尾零的整数表现）。</summary>
    public static string ToJsNumberString(double value)
    {
        if (double.IsNaN(value)) return "NaN";
        if (double.IsPositiveInfinity(value)) return "Infinity";
        if (double.IsNegativeInfinity(value)) return "-Infinity";
        if (value == Math.Floor(value) && Math.Abs(value) < 1e21)
        {
            return ((long)value).ToString(CultureInfo.InvariantCulture);
        }
        return value.ToString("R", CultureInfo.InvariantCulture);
    }

    private static readonly char[] Base36Chars = "0123456789abcdefghijklmnopqrstuvwxyz".ToCharArray();

    /// <summary>
    /// 整数 → base-36 字符串（小写），与 JavaScript 的 (n).toString(36) 完全一致。
    /// 自实现而非用 Convert.ToString(n, 36)：后者的进制支持范围与 JS 不一致，且跨版本行为不稳。
    /// </summary>
    public static string ToBase36(long value)
    {
        if (value == 0) return "0";

        bool negative = value < 0;
        ulong v = negative ? unchecked((ulong)(-(value + 1)) + 1UL) : (ulong)value;

        var sb = new System.Text.StringBuilder(13);
        while (v > 0)
        {
            sb.Insert(0, Base36Chars[(int)(v % 36)]);
            v /= 36;
        }
        return negative ? "-" + sb : sb.ToString();
    }

    /// <summary>等价于 JavaScript 的 Number(text)（含空串为 0、十六进制、指数等特例）。</summary>
    public static bool TryParseJsNumber(string? text, out double value)
    {
        value = 0;
        if (text is null) return false;

        string s = text.Trim();
        if (s.Length == 0)
        {
            value = 0;          // JavaScript: Number("") === 0
            return true;
        }

        if (s.StartsWith("0x", StringComparison.OrdinalIgnoreCase) || s.StartsWith("0X", StringComparison.OrdinalIgnoreCase))
        {
            string hex = s[2..];
            if (hex.Length == 0) return false;
            foreach (char c in hex)
            {
                bool ok = c is >= '0' and <= '9' or >= 'a' and <= 'f' or >= 'A' and <= 'F';
                if (!ok) return false;
            }
            value = Convert.ToInt64(hex, 16);
            return true;
        }

        if (s is "Infinity" or "+Infinity")
        {
            value = double.PositiveInfinity;
            return true;
        }
        if (s is "-Infinity")
        {
            value = double.NegativeInfinity;
            return true;
        }

        return double.TryParse(s, NumberStyles.Float, CultureInfo.InvariantCulture, out value);
    }
}
