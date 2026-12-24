namespace Workbench.Core;

public sealed record PaneLayout(bool Horizontal, ScreenRect[] Members, ScreenRect[] Dividers, double[] Shares)
{
    public static PaneLayout? Create(StageLayout stage, bool horizontal, IReadOnlyList<double> weights)
    {
        int count = weights.Count;
        int length = horizontal ? stage.Primary.Width : stage.Primary.Height;
        int gap = stage.SplitDividerWidth;
        int minimum = horizontal ? stage.MinimumPaneWidth : Math.Max(1, stage.MinimumPaneWidth * 9 / 16);
        int available = length - Math.Max(0, count - 1) * gap;
        if (stage.Primary.IsEmpty || count == 0 || available < minimum * (long)count)
            return null;

        double[] shares = Normalize(weights);
        bool[] clamped = new bool[count];
        double remainingPixels = available;
        double remainingShare = 1;
        for (int pass = 0; pass < count; pass++)
        {
            int next = -1;
            for (int index = 0; index < count; index++)
            {
                if (!clamped[index] && remainingPixels * shares[index] < minimum * remainingShare)
                {
                    next = index;
                    break;
                }
            }
            if (next < 0)
                break;
            clamped[next] = true;
            remainingPixels -= minimum;
            remainingShare -= shares[next];
        }

        var members = new ScreenRect[count];
        var dividers = new ScreenRect[count - 1];
        int start = horizontal ? stage.Primary.Left : stage.Primary.Top;
        double cumulative = 0;
        int lastBoundary = 0;
        for (int index = 0; index < count; index++)
        {
            cumulative += clamped[index] ? minimum : remainingPixels * shares[index] / remainingShare;
            int next = index == count - 1 ? available : (int)Math.Round(cumulative);
            int offset = start + index * gap;
            members[index] = Slice(stage.Primary, horizontal, offset + lastBoundary, offset + next);
            if (index < dividers.Length)
                dividers[index] = Slice(stage.Primary, horizontal, offset + next, offset + next + gap);
            lastBoundary = next;
        }
        double[] effectiveShares = members.Select(member => (horizontal ? member.Width : member.Height) / (double)available).ToArray();
        return new PaneLayout(horizontal, members, dividers, effectiveShares);
    }

    public double[] ResizeAdjacent(int index, int screenPosition, StageLayout stage)
    {
        ScreenRect before = Members[index];
        ScreenRect after = Members[index + 1];
        int start = Horizontal ? before.Left : before.Top;
        int end = Horizontal ? after.Right : after.Bottom;
        int gap = stage.SplitDividerWidth;
        int available = end - start - gap;
        int minimum = Horizontal ? stage.MinimumPaneWidth : Math.Max(1, stage.MinimumPaneWidth * 9 / 16);
        int left = Math.Clamp(screenPosition - start - gap / 2, minimum, Math.Max(minimum, available - minimum));
        var result = (double[])Shares.Clone();
        double pair = result[index] + result[index + 1];
        result[index] = pair * left / Math.Max(1, available);
        result[index + 1] = pair - result[index];
        return result;
    }

    private static double[] Normalize(IReadOnlyList<double> weights)
    {
        double[] result = weights.Select(weight => double.IsFinite(weight) && weight > 0 ? weight : 1).ToArray();
        double maximum = result.Max();
        for (int index = 0; index < result.Length; index++)
            result[index] = Math.Max(result[index] / maximum, 1e-9);
        double sum = result.Sum();
        return result.Select(weight => weight / sum).ToArray();
    }

    private static ScreenRect Slice(ScreenRect bounds, bool horizontal, int first, int last) => horizontal
        ? bounds with { Left = first, Right = last } : bounds with { Top = first, Bottom = last };
}
