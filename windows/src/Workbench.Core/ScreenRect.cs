namespace Workbench.Core;

/// <summary>A rectangle in physical desktop pixels with exclusive right and bottom edges.</summary>
public readonly record struct ScreenRect(int Left, int Top, int Right, int Bottom)
{
    public int Width => Right - Left;
    public int Height => Bottom - Top;
    public bool IsEmpty => Left >= Right || Top >= Bottom;

    public bool Contains(ScreenRect other) =>
        !other.IsEmpty && Left <= other.Left && Top <= other.Top &&
        Right >= other.Right && Bottom >= other.Bottom;

    public bool ApproximatelyEquals(ScreenRect other, int tolerance)
    {
        ArgumentOutOfRangeException.ThrowIfNegative(tolerance);

        return Math.Abs((long)Left - other.Left) <= tolerance &&
            Math.Abs((long)Top - other.Top) <= tolerance &&
            Math.Abs((long)Right - other.Right) <= tolerance &&
            Math.Abs((long)Bottom - other.Bottom) <= tolerance;
    }
}
