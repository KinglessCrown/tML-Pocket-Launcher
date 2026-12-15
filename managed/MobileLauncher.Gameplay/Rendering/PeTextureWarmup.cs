using System;
using System.Collections.Generic;
using System.IO;
using System.Linq;
using System.Threading;
using Microsoft.Xna.Framework.Graphics;
using ReLogic.Content;
using Terraria;
using Terraria.GameContent;

namespace MobileJoystick;

internal sealed class PeTextureWarmup : MobileSystem
{
    private const int MaxEntries = 192;
    private const int MaxBytes = 16 * 1024 * 1024;
    private const int MaxTextureBytes = 1024 * 1024;
    private static readonly object Sync = new();
    private static PeTextureWarmup active;
    private readonly LinkedList<string> recent = new();
    private readonly HashSet<string> names = new(StringComparer.Ordinal);
    private string historyPath;
    private Timer flush;
    private bool dirty;

    public override void Load()
    {
        if (!Main.dedServ)
            On_Main.LoadBackground += SyncBackgroundDimensions;
    }

    private static bool IsBackgroundTexture(string path) =>
        path.StartsWith("Images/Background_", StringComparison.OrdinalIgnoreCase);

    private static void SyncBackgroundDimensions(On_Main.orig_LoadBackground orig, Main self, int i)
    {
        orig(self, i);

        // Vanilla Main.LoadBackground only populates Main.backgroundWidth/Height when
        // TextureAssets.Background[i].State == AssetState.NotLoaded. If warmup or a mod
        // already requested the asset asynchronously, those arrays stay 0 and DrawBackground()
        // throws DivideByZeroException across every renderer (GLES3, ANGLE, Vulkan, DXVK).
        var assets = TextureAssets.Background;
        var widths = Main.backgroundWidth;
        var heights = Main.backgroundHeight;
        if (assets == null || widths == null || heights == null)
            return;
        if ((uint)i >= (uint)assets.Length || (uint)i >= (uint)widths.Length || (uint)i >= (uint)heights.Length)
            return;
        if (widths[i] > 0 && heights[i] > 0)
            return;

        var asset = assets[i];
        if (asset == null)
            return;

        if (!asset.IsLoaded)
        {
            string assetPath = !string.IsNullOrEmpty(asset.Name) ? asset.Name : ("Images/Background_" + i);
            asset = Main.Assets.Request<Texture2D>(assetPath, AssetRequestMode.ImmediateLoad);
            assets[i] = asset;
        }

        var texture = asset?.Value;
        if (texture != null && texture.Width > 0 && texture.Height > 0)
        {
            widths[i] = texture.Width;
            heights[i] = texture.Height;
        }
    }

    public override void PostSetupContent()
    {
        string cache = Environment.GetEnvironmentVariable("TML_PE_TEXTURE_CACHE");
        if (string.IsNullOrEmpty(cache) || PeTextureSource.Current is not { } source)
            return;

        historyPath = Path.Combine(cache, "recent-textures.txt");
        string[] previous = Array.Empty<string>();
        try
        {
            if (File.Exists(historyPath) && new FileInfo(historyPath).Length <= 65536)
                previous = File.ReadLines(historyPath)
                    .Take(MaxEntries)
                    .Where(path => !IsBackgroundTexture(path) && source.GetRawLength(path) > 0)
                    .ToArray();
        }
        catch (IOException error) { MobileControlsSession.Logger.Debug("PE texture history unavailable", error); }
        catch (UnauthorizedAccessException error) { MobileControlsSession.Logger.Debug("PE texture history unavailable", error); }

        lock (Sync)
        {
            foreach (string path in previous)
                if (names.Add(path)) recent.AddLast(path);
            flush = new Timer(_ => Save(), null, Timeout.Infinite, Timeout.Infinite);
            active = this;
        }

        string[] starter = { "Images/Inventory_Back", "Images/Inventory_Back2", "Images/Heart", "Images/Mana",
            "Images/Item_3507", "Images/Item_3509", "Images/Item_3506" };
        int remaining = MaxBytes;
        foreach (string path in starter.Concat(previous).Distinct(StringComparer.Ordinal))
        {
            if (IsBackgroundTexture(path)) continue;
            int size = source.GetRawLength(path);
            if (size <= 0 || size > MaxTextureBytes || size > remaining) continue;
            Main.Assets.Request<Texture2D>(path, AssetRequestMode.AsyncLoad);
            remaining -= size;
        }
    }

    // Called only when the PE source actually serves a texture, including from reader workers.
    internal static void Record(string path)
    {
        if (Main.gameMenu) return;
        path = path.Replace('\\', '/');
        if (IsBackgroundTexture(path)) return;
        lock (Sync)
        {
            var session = active;
            if (session == null) return;
            if (!session.names.Add(path)) return;
            session.recent.AddFirst(path);
            if (session.recent.Count > MaxEntries)
            {
                session.names.Remove(session.recent.Last.Value);
                session.recent.RemoveLast();
            }
            if (!session.dirty) session.flush.Change(10000, Timeout.Infinite);
            session.dirty = true;
        }
    }

    private readonly object fileLock = new();
    private void Save()
    {
        lock (fileLock)
        {
            string[] snapshot;
            lock (Sync)
            {
                if (!dirty) return;
                snapshot = recent.ToArray();
                dirty = false;
            }
            try
            {
                string temp = historyPath + "." + Environment.ProcessId + ".tmp";
                File.WriteAllLines(temp, snapshot);
                File.Move(temp, historyPath, true);
            }
            catch (IOException error) { MobileControlsSession.Logger.Debug("Could not save PE texture history", error); }
            catch (UnauthorizedAccessException error) { MobileControlsSession.Logger.Debug("Could not save PE texture history", error); }
        }
    }

    public override void OnWorldUnload() => Save();

    public override void Unload()
    {
        if (!Main.dedServ)
            On_Main.LoadBackground -= SyncBackgroundDimensions;
        lock (Sync)
        {
            if (active == this) active = null;
            flush?.Dispose();
        }
        Save();
    }
}
