//! Phase 3 Native Rust OpenGL ES 3.0 Screens:
//! - Settings Workspace (7 categories + live search + Storage + About + embedded Patches + draggable sliders)
//! - Control Pack Library & Interactive 16:9 Control Canvas Preview
//! - Syntax-Highlighted Diagnostic Log Console
//! - Session Activity Timeline
//! - Launcher News Feed

use crate::atlas::TextureAtlas;
use crate::renderer::{DrawList, Rect};
use crate::state::*;
use crate::ui_home::{OpenDropdown, UiController};
use crate::ui_library;
use crate::ui_widgets::*;

struct FlowLayout {
    start_x: f32,
    max_x: f32,
    x: f32,
    y: f32,
    row_h: f32,
    gap_x: f32,
    gap_y: f32,
}

impl FlowLayout {
    fn new(start_x: f32, max_x: f32, y: f32, row_h: f32, gap_x: f32, gap_y: f32) -> Self {
        Self {
            start_x,
            max_x,
            x: start_x,
            y,
            row_h,
            gap_x,
            gap_y,
        }
    }

    fn place(&mut self, w: f32) -> Rect {
        let clamped_w = w.min((self.max_x - self.start_x).max(40.0));
        if self.x > self.start_x + 0.5 && self.x + clamped_w > self.max_x {
            self.x = self.start_x;
            self.y += self.row_h + self.gap_y;
        }
        let r = Rect::new(self.x, self.y, clamped_w, self.row_h);
        self.x += clamped_w + self.gap_x;
        r
    }

    fn bottom(&self) -> f32 {
        self.y + self.row_h
    }
}

fn is_visible_y(y: f32, h: f32, viewport: Rect, dp: f32) -> bool {
    let m = 140.0 * dp;
    y + h >= viewport.y - m && y <= viewport.bottom() + m
}

fn pill_style(code: u8) -> PillStyle {
    match code {
        1 => PillStyle::Primary,
        2 => PillStyle::Selected,
        3 => PillStyle::Destructive,
        _ => PillStyle::Normal,
    }
}

// ---------------------------------------------------------------------------
// 1. Settings Workspace (+ Standalone Storage / About)
// ---------------------------------------------------------------------------

#[allow(clippy::too_many_arguments)]
pub fn build_settings(
    ctrl: &mut UiController,
    state: &UiState,
    settings: &SettingsState,
    palette: &ThemePalette,
    body_rect: Rect,
    portrait: bool,
    dp: f32,
    atlas: &mut TextureAtlas,
    list: &mut DrawList,
) -> f32 {
    let liquid = state.skin == Skin::Liquid;
    let card_r = if liquid { 22.0 * dp } else { 12.0 * dp };
    let power = if liquid { 4.0 } else { 2.0 };

    let show_rail = !settings.standalone && !settings.categories.is_empty();
    let split_landscape = show_rail && !portrait && body_rect.w >= 580.0 * dp;

    let pane_rect;
    let mut start_y = body_rect.y - ctrl.scroll_y;

    if split_landscape {
        let rail_w = if body_rect.w <= 760.0 * dp {
            164.0 * dp
        } else if body_rect.w >= 960.0 * dp {
            216.0 * dp
        } else {
            186.0 * dp
        };
        let gap = 12.0 * dp;
        let rail_r = Rect::new(body_rect.x, body_rect.y, rail_w, body_rect.h);
        pane_rect = Rect::new(rail_r.right() + gap, body_rect.y, (body_rect.w - rail_w - gap).max(200.0 * dp), body_rect.h);
        ctrl.scroll_viewport = pane_rect;

        // Fixed left category rail (dynamically sized, applying shayann07/liquidglass resting vs active lens rules)
        let prev_clip = ctrl.hit_clip;
        ctrl.hit_clip = Some(rail_r);
        let mut ry = rail_r.y;
        let search_r = Rect::new(rail_r.x, ry, rail_r.w, 36.0 * dp);
        let (p_srch, srch_d) = ctrl.push_hit_bounced(4000, search_r, "prompt:settings.search", true);
        if let Some(clr_r) = draw_search_bar(
            state,
            palette,
            srch_d,
            &settings.search_query,
            &settings.s_search_hint,
            "",
            state.active_search_key == "settings",
            ctrl.ui_time,
            p_srch,
            dp,
            atlas,
            list,
        ) {
            ctrl.push_hit(4001, clr_r, "search.clear:settings", true);
        }
        ry += 44.0 * dp;

        let n_cats = settings.categories.len().max(1) as f32;
        let avail_h = (rail_r.bottom() - ry).max(60.0 * dp);
        let row_step = ((avail_h - 14.0 * dp) / n_cats).clamp(32.0 * dp, 48.0 * dp);
        let item_h = (row_step - 4.0 * dp).max(28.0 * dp);
        let rail_box_h = (n_cats * row_step + 14.0 * dp).min(avail_h);
        let rail_panel = Rect::new(rail_r.x, ry, rail_r.w, rail_box_h);
        list.glass(glass_spec(state, palette, rail_panel, if liquid { 24.0 * dp } else { card_r }, power, 1.05, Rgba::TRANSPARENT, 0.0));
        list.push_scissor(rail_panel);

        let mut cat_rects: Vec<Rect> = Vec::with_capacity(settings.categories.len());
        let mut sel_idx: Option<usize> = None;
        let mut cy = rail_panel.y + 7.0 * dp;
        for (i, cat) in settings.categories.iter().enumerate() {
            cat_rects.push(Rect::new(rail_panel.x + 7.0 * dp, cy, rail_panel.w - 14.0 * dp, item_h));
            if cat.selected {
                sel_idx = Some(i);
            }
            cy += row_step;
        }

        // Animated Liquid Glass sliding category indicator (persistently Liquid Glass at rest & on press)
        if let Some(si) = sel_idx {
            let target_r = cat_rects[si];
            ctrl.settings_cat_lens.step(target_r, ctrl.last_dt, state.motion);
            let lens_r = ctrl.settings_cat_lens.as_rect().scale_centered(ctrl.settings_cat_bounce.scale);
            let rad = if liquid { lens_r.h * 0.48 } else { 10.0 * dp };
            let active_glass = ctrl.settings_cat_bounce.is_bouncing() || ctrl.is_settings_cat_pressed();
            if liquid {
                let tint = palette.primary.with_alpha(if active_glass {
                    if state.dark { 0.28 } else { 0.18 }
                } else if state.dark {
                    0.22
                } else {
                    0.13
                });
                list.glass(glass_spec(
                    state,
                    palette,
                    lens_r,
                    rad,
                    2.0,
                    0.62,
                    tint,
                    if active_glass { 0.75 } else { 0.0 },
                ));
            } else {
                let fill = palette.primary.with_alpha(if state.dark { 0.22 } else { 0.13 });
                list.rect_rounded(lens_r, rad, 2.0, fill);
            }
        }

        for (i, cat) in settings.categories.iter().enumerate() {
            let item_r = cat_rects[i];
            let hid = 4010 + i as u32;
            let (p, item_d) = ctrl.push_hit_bounced(hid, item_r, format!("settings.cat:{}", cat.id), true);
            let rad = if liquid { item_h * 0.48 } else { 9.0 * dp };
            if !cat.selected && p > 0.01 {
                list.rect_rounded(item_d, rad, 2.0, palette.on_surface.with_alpha(0.08));
            }
            let tint = if cat.selected { palette.primary } else { palette.on_surface_variant };
            let ico_sz = (item_h * 0.44).clamp(14.0 * dp, 17.0 * dp);
            list.icon(Rect::new(item_d.x + 11.0 * dp, item_d.y + (item_d.h - ico_sz) * 0.5, ico_sz, ico_sz), cat.icon, tint);
            let badge_w = if cat.badge.is_empty() { 0.0 } else { 26.0 * dp };
            let tx = item_d.x + 11.0 * dp + ico_sz + 8.0 * dp;
            let tw = (item_d.right() - tx - badge_w - 6.0 * dp).max(40.0 * dp);
            let font_px = if item_h < 33.0 * dp { 11.5 * dp } else { 12.5 * dp };
            let (_, th) = measure_text_w(atlas, &cat.label, font_px, cat.selected, tw);
            list.text(atlas, &cat.label, tx, item_d.y + (item_d.h - th) * 0.5, font_px, cat.selected, tw, 1, 0, if cat.selected { palette.primary } else { palette.on_surface });
            if !cat.badge.is_empty() {
                let bh = 18.0 * dp;
                let br = Rect::new(item_d.right() - 26.0 * dp, item_d.y + (item_d.h - bh) * 0.5, 22.0 * dp, bh);
                draw_badge(br, &cat.badge, palette.selected, palette.primary, 9.5 * dp, true, atlas, list);
            }
        }
        list.pop_scissor();
        ctrl.hit_clip = prev_clip;
    } else {
        pane_rect = body_rect;
        if show_rail {
            // Compact portrait header: inline glass search + bounced category chips
            let mut y = start_y;
            let search_r = Rect::new(body_rect.x, y, body_rect.w, 38.0 * dp);
            let (p_srch, srch_d) = ctrl.push_hit_bounced(4000, search_r, "prompt:settings.search", true);
            if let Some(clr_r) = draw_search_bar(
                state,
                palette,
                srch_d,
                &settings.search_query,
                &settings.s_search_hint,
                "",
                state.active_search_key == "settings",
                ctrl.ui_time,
                p_srch,
                dp,
                atlas,
                list,
            ) {
                ctrl.push_hit(4001, clr_r, "search.clear:settings", true);
            }
            y += 46.0 * dp;

            let mut flow = FlowLayout::new(body_rect.x, body_rect.right(), y, 34.0 * dp, 6.0 * dp, 6.0 * dp);
            for (i, cat) in settings.categories.iter().enumerate() {
                let lbl = if cat.badge.is_empty() {
                    cat.label.clone()
                } else {
                    format!("{} {}", cat.label, cat.badge)
                };
                let w = measure_pill_w(atlas, &lbl, 12.0 * dp, true, dp);
                let cr = flow.place(w);
                let (p, cr_d) = ctrl.push_hit_bounced(4010 + i as u32, cr, format!("settings.cat:{}", cat.id), true);
                draw_pill_button(
                    state,
                    palette,
                    cr_d,
                    &lbl,
                    Some(cat.icon),
                    if cat.selected { PillStyle::Selected } else { PillStyle::Normal },
                    true,
                    p,
                    dp,
                    atlas,
                    list,
                );
            }
            start_y = flow.bottom() + 10.0 * dp;
        }
    }

    // Embedded Game Patches view when "游戏补丁" category is active
    if let Some(patches) = &settings.embedded_patches {
        if split_landscape {
            let prev_clip = ctrl.hit_clip;
            ctrl.hit_clip = Some(pane_rect);
            list.push_scissor(pane_rect);
            let h = ui_library::build_patches(ctrl, state, patches, palette, pane_rect, dp, atlas, list);
            list.pop_scissor();
            ctrl.hit_clip = prev_clip;
            return h;
        } else {
            let sub = Rect::new(pane_rect.x, start_y + ctrl.scroll_y, pane_rect.w, pane_rect.h);
            let header_used = (start_y + ctrl.scroll_y) - body_rect.y;
            let h = ui_library::build_patches(ctrl, state, patches, palette, sub, dp, atlas, list);
            return header_used + h;
        }
    }

    let prev_pane_clip = ctrl.hit_clip;
    if split_landscape {
        ctrl.hit_clip = Some(pane_rect);
        list.push_scissor(pane_rect);
    }

    let origin_y = body_rect.y - ctrl.scroll_y;
    let mut y = if split_landscape { pane_rect.y - ctrl.scroll_y } else { start_y };
    let mut hit_id: u32 = 4100;

    for panel in &settings.panels {
        y = draw_settings_panel(
            ctrl,
            state,
            panel,
            palette,
            pane_rect,
            y,
            dp,
            &mut hit_id,
            atlas,
            list,
        ) + 10.0 * dp;
    }

    if split_landscape {
        list.pop_scissor();
        ctrl.hit_clip = prev_pane_clip;
        (y - (pane_rect.y - ctrl.scroll_y)) + 16.0 * dp
    } else {
        (y - origin_y) + 16.0 * dp
    }
}

#[allow(clippy::too_many_arguments)]
fn draw_settings_panel(
    ctrl: &mut UiController,
    state: &UiState,
    panel: &SettingPanel,
    palette: &ThemePalette,
    pane_rect: Rect,
    start_y: f32,
    dp: f32,
    hit_id: &mut u32,
    atlas: &mut TextureAtlas,
    list: &mut DrawList,
) -> f32 {
    let liquid = state.skin == Skin::Liquid;
    let card_r = if liquid { 24.0 * dp } else { 12.0 * dp };
    let power = if liquid { 4.0 } else { 2.0 };
    let pad = if liquid { 18.0 * dp } else { 16.0 * dp };
    let block_gap = if liquid { 12.0 * dp } else { 10.0 * dp };
    let inner_x = pane_rect.x + pad;
    let inner_w = (pane_rect.w - pad * 2.0).max(100.0 * dp);

    // Pass 1 (zero GPU text uploads): estimate panel & block heights from cache/estimates
    // so off-screen panels and blocks NEVER crowd the GPU text atlas.
    let mut h = pad;
    let has_header = !panel.title.is_empty() || panel.collapsible || panel.has_master_toggle;
    let mut header_h = 0.0;
    if has_header {
        header_h += 34.0 * dp;
        if !panel.subtitle.is_empty() && (!panel.collapsible || panel.expanded) {
            let (_, sh) = measure_text_cached_or_est(atlas, &panel.subtitle, 11.5 * dp, false, inner_w, 4);
            header_h += sh + 6.0 * dp;
        }
        if !panel.collapsible || panel.expanded {
            header_h += 8.0 * dp;
        }
        h += header_h;
    }

    let show_blocks = !panel.collapsible || panel.expanded;
    let mut block_heights: Vec<f32> = Vec::with_capacity(if show_blocks { panel.blocks.len() } else { 0 });
    if show_blocks {
        let mut cursor_y = start_y + pad + header_h;
        for block in &panel.blocks {
            let est_bh = measure_setting_block_lazy(block, inner_w, dp, atlas, false);
            let bh = if is_visible_y(cursor_y, est_bh, pane_rect, dp) {
                measure_setting_block_lazy(block, inner_w, dp, atlas, true)
            } else {
                est_bh
            };
            block_heights.push(bh);
            cursor_y += bh + block_gap;
            h += bh + block_gap;
        }
        if !panel.blocks.is_empty() {
            h -= block_gap - 2.0 * dp;
        }
    }
    h += pad - 2.0 * dp;

    let panel_r = Rect::new(pane_rect.x, start_y, pane_rect.w, h);
    if !is_visible_y(start_y, h, pane_rect, dp) {
        // Reserve deterministic hit IDs even when culled off-screen
        *hit_id = hit_id.wrapping_add(panel.blocks.len() as u32 * 24 + 8);
        return panel_r.bottom();
    }

    // shayann07/liquidglass GlassMaterialDefaults.panel: calm frosted backdrop squircle
    list.glass(glass_spec(state, palette, panel_r, card_r, power, 1.05, Rgba::TRANSPARENT, 0.0));

    let mut cy = start_y + pad;
    if has_header {
        let mut title_x = inner_x;
        let mut right_edge = inner_x + inner_w;

        if panel.has_master_toggle {
            let sw_w = if liquid { 48.0 * dp } else { 40.0 * dp };
            let sw_h = if liquid { 26.0 * dp } else { 24.0 * dp };
            let sw_r = Rect::new(right_edge - sw_w, cy + (34.0 * dp - sw_h) * 0.5, sw_w, sw_h);
            let hid = next_id(hit_id);
            let p_sw = ctrl.push_hit(hid, sw_r.inset(-6.0 * dp, -6.0 * dp), panel.master_action.as_str(), true);
            draw_toggle_switch(state, palette, sw_r, panel.master_checked, true, p_sw, dp, list);
            right_edge = sw_r.x - 10.0 * dp;
            if !panel.master_label.is_empty() {
                let (lw, lh) = measure_text_w(atlas, &panel.master_label, 11.5 * dp, true, 72.0 * dp);
                list.text(
                    atlas,
                    &panel.master_label,
                    right_edge - lw,
                    cy + (34.0 * dp - lh) * 0.5,
                    11.5 * dp,
                    true,
                    72.0 * dp,
                    1,
                    0,
                    if panel.master_checked { palette.primary } else { palette.on_surface_variant },
                );
                right_edge -= lw + 8.0 * dp;
            }
        }

        if panel.collapsible {
            let hdr_hit = Rect::new(inner_x - 6.0 * dp, cy - 2.0 * dp, (right_edge - inner_x + 6.0 * dp).max(60.0 * dp), 36.0 * dp);
            let hid = next_id(hit_id);
            let (p_hdr, hdr_d) = ctrl.push_hit_bounced(hid, hdr_hit, panel.expand_action.as_str(), true);
            if p_hdr > 0.01 {
                list.rect_rounded(hdr_d, 12.0 * dp, 2.0, palette.on_surface.with_alpha(0.06));
            }
            let pill_sz = 24.0 * dp;
            let pill_r = Rect::new(title_x, cy + (34.0 * dp - pill_sz) * 0.5, pill_sz, pill_sz).scale_centered(ctrl.bounce_scale(hid));
            list.rect_rounded(pill_r, pill_sz * 0.5, 2.0, palette.primary.with_alpha(if state.dark { 0.16 } else { 0.11 }));
            let arrow = if panel.expanded { "▾" } else { "▸" };
            let (_, ah) = measure_text_w(atlas, arrow, 13.0 * dp, true, pill_sz);
            list.text(atlas, arrow, pill_r.x, pill_r.y + (pill_r.h - ah) * 0.5, 13.0 * dp, true, pill_sz, 1, 1, palette.primary);
            title_x += pill_sz + 8.0 * dp;
        }

        let max_tw = (right_edge - title_x).max(60.0 * dp);
        let (_, th) = measure_text_w(atlas, &panel.title, 15.5 * dp, true, max_tw);
        list.text(atlas, &panel.title, title_x, cy + (34.0 * dp - th) * 0.5, 15.5 * dp, true, max_tw, 1, 0, palette.on_surface);
        cy += 34.0 * dp;

        if !panel.subtitle.is_empty() && show_blocks {
            let (_, sh) = list.text(atlas, &panel.subtitle, inner_x, cy, 11.5 * dp, false, inner_w, 4, 0, palette.on_surface_variant);
            cy += sh + 6.0 * dp;
        }
        if show_blocks {
            if liquid && !panel.blocks.is_empty() {
                list.rect_rounded(
                    Rect::new(inner_x, cy + 2.0 * dp, inner_w, 0.75 * dp),
                    0.0,
                    2.0,
                    palette.on_surface.with_alpha(if state.dark { 0.10 } else { 0.07 }),
                );
            }
            cy += 8.0 * dp;
        }
    }

    if show_blocks {
        let total_blocks = panel.blocks.len();
        for (idx, (block, &bh)) in panel.blocks.iter().zip(block_heights.iter()).enumerate() {
            let br = Rect::new(inner_x, cy, inner_w, bh);
            if is_visible_y(cy, bh, pane_rect, dp) {
                draw_setting_block(ctrl, state, block, palette, br, dp, hit_id, atlas, list);
                // Clean iOS 26 inset hairline between adjacent setting rows inside a frosted panel
                if liquid && idx + 1 < total_blocks {
                    let is_div = matches!(block, SettingBlock::Divider { .. })
                        || matches!(panel.blocks.get(idx + 1), Some(SettingBlock::Divider { .. }));
                    if !is_div {
                        list.rect_rounded(
                            Rect::new(inner_x, cy + bh + block_gap * 0.5, inner_w, 0.75 * dp),
                            0.0,
                            2.0,
                            palette.on_surface.with_alpha(if state.dark { 0.08 } else { 0.06 }),
                        );
                    }
                }
            } else {
                *hit_id = hit_id.wrapping_add(24);
            }
            cy += bh + block_gap;
        }
    }

    panel_r.bottom()
}

fn next_id(counter: &mut u32) -> u32 {
    let id = *counter;
    *counter = counter.wrapping_add(1);
    id
}

fn m_text(atlas: &mut TextureAtlas, text: &str, font_px: f32, bold: bool, max_w: f32, max_lines: i32, request: bool) -> (f32, f32) {
    if request {
        if max_lines <= 1 {
            measure_text_w(atlas, text, font_px, bold, max_w)
        } else {
            measure_text_multiline(atlas, text, font_px, bold, max_w, max_lines)
        }
    } else {
        measure_text_cached_or_est(atlas, text, font_px, bold, max_w, max_lines)
    }
}

fn m_pill(atlas: &mut TextureAtlas, label: &str, font_px: f32, has_icon: bool, dp: f32, request: bool) -> f32 {
    if request {
        measure_pill_w(atlas, label, font_px, has_icon, dp)
    } else {
        measure_pill_w_cached(atlas, label, font_px, has_icon, dp)
    }
}

fn action_button_icon(action: &str) -> Option<u8> {
    match action {
        "settings.exportPreset" => Some(30),
        "settings.importPreset" => Some(9),
        _ => None,
    }
}

fn is_dropdown_chips(title: &str, chips: &[SettingChip]) -> bool {
    !title.is_empty() && !chips.is_empty() && chips.iter().all(|c| c.progress < 0)
}

fn measure_setting_block_lazy(block: &SettingBlock, width: f32, dp: f32, atlas: &mut TextureAtlas, req: bool) -> f32 {
    match block {
        SettingBlock::Banner { text, btn_label, .. } => {
            let bw = if btn_label.is_empty() { 0.0 } else { m_pill(atlas, btn_label, 11.5 * dp, false, dp, req) + 10.0 * dp };
            let tw = (width - 20.0 * dp - bw).max(80.0 * dp);
            let (_, th) = m_text(atlas, text, 11.5 * dp, false, tw, 5, req);
            (th + 18.0 * dp).max(if btn_label.is_empty() { 34.0 * dp } else { 44.0 * dp })
        }
        SettingBlock::ActionRow { title, detail, icon, badge, buttons } => {
            let narrow = width < 420.0 * dp;
            let icon_w = if *icon == 255 { 0.0 } else { 24.0 * dp };
            let mut right_w = if badge.is_empty() { 0.0 } else { m_text(atlas, badge, 11.0 * dp, true, 160.0 * dp, 1, req).0 + 22.0 * dp };
            for b in buttons {
                let has_ico = action_button_icon(&b.action).is_some();
                right_w += m_pill(atlas, &b.label, 12.0 * dp, has_ico, dp, req) + 6.0 * dp;
            }
            let stacked = narrow || right_w > width * 0.54;
            let text_w = if stacked {
                (width - icon_w).max(80.0 * dp)
            } else {
                (width - icon_w - right_w - 10.0 * dp).max(100.0 * dp)
            };
            let (_, th) = m_text(atlas, title, 13.0 * dp, true, text_w, 2, req);
            let dh = if detail.is_empty() {
                0.0
            } else {
                m_text(atlas, detail, 11.5 * dp, false, text_w, 5, req).1 + 4.0 * dp
            };
            let text_h = th + dh;
            if stacked && (!buttons.is_empty() || !badge.is_empty()) {
                let mut flow = FlowLayout::new(0.0, width, 0.0, 32.0 * dp, 6.0 * dp, 6.0 * dp);
                if !badge.is_empty() {
                    let bw = m_text(atlas, badge, 11.0 * dp, true, 180.0 * dp, 1, req).0 + 18.0 * dp;
                    flow.place(bw);
                }
                for b in buttons {
                    let has_ico = action_button_icon(&b.action).is_some();
                    flow.place(m_pill(atlas, &b.label, 12.0 * dp, has_ico, dp, req));
                }
                text_h + 10.0 * dp + flow.bottom() + 4.0 * dp
            } else {
                text_h.max(38.0 * dp) + 4.0 * dp
            }
        }
        SettingBlock::ToggleRow { title, detail, warning, .. } => {
            let text_w = (width - 54.0 * dp).max(80.0 * dp);
            let (_, th) = m_text(atlas, title, 13.0 * dp, true, text_w, 2, req);
            let dh = if detail.is_empty() {
                0.0
            } else {
                m_text(atlas, detail, 11.5 * dp, false, text_w, 4, req).1 + 4.0 * dp
            };
            let wh = if warning.is_empty() {
                0.0
            } else {
                m_text(atlas, warning, 11.0 * dp, false, width, 3, req).1 + 6.0 * dp
            };
            (th + dh).max(34.0 * dp) + wh + 4.0 * dp
        }
        SettingBlock::ChipsRow { title, detail, warning, chips } => {
            if is_dropdown_chips(title, chips) {
                let active_lbl = chips
                    .iter()
                    .find(|c| c.selected)
                    .or_else(|| chips.first())
                    .map(|c| c.label.as_str())
                    .unwrap_or("");
                let trig_w = (m_text(atlas, active_lbl, 12.0 * dp, true, width * 0.44, 1, req).0 + 38.0 * dp)
                    .clamp(108.0 * dp, (width * 0.48).max(118.0 * dp));
                let stacked = width < 340.0 * dp;
                let text_w = if stacked { width } else { (width - trig_w - 12.0 * dp).max(90.0 * dp) };
                let (_, th) = m_text(atlas, title, 13.0 * dp, true, text_w, 2, req);
                let dh = if detail.is_empty() {
                    0.0
                } else {
                    m_text(atlas, detail, 11.5 * dp, false, text_w, 4, req).1 + 4.0 * dp
                };
                let wh = if warning.is_empty() {
                    0.0
                } else {
                    m_text(atlas, warning, 11.0 * dp, false, width, 3, req).1 + 6.0 * dp
                };
                let body_h = if stacked {
                    th + dh + 8.0 * dp + 36.0 * dp
                } else {
                    (th + dh).max(38.0 * dp)
                };
                return body_h + wh + 4.0 * dp;
            }
            let mut h = 0.0;
            if !title.is_empty() {
                let (_, th) = m_text(atlas, title, 13.0 * dp, true, width, 2, req);
                h += th + 3.0 * dp;
            }
            if !detail.is_empty() {
                let (_, dh) = m_text(atlas, detail, 11.5 * dp, false, width, 4, req);
                h += dh + 6.0 * dp;
            }
            if !chips.is_empty() {
                let mut flow = FlowLayout::new(0.0, width, 0.0, 32.0 * dp, 6.0 * dp, 6.0 * dp);
                for ch in chips {
                    flow.place(m_pill(atlas, &ch.label, 11.5 * dp, false, dp, req));
                }
                h += flow.bottom() + 4.0 * dp;
            }
            if !warning.is_empty() {
                let (_, wh) = m_text(atlas, warning, 11.0 * dp, false, width, 3, req);
                h += wh + 4.0 * dp;
            }
            h.max(36.0 * dp)
        }
        SettingBlock::OptionCards { cols_wide, cards } => {
            if cards.is_empty() {
                return 0.0;
            }
            let cols = if width >= 540.0 * dp {
                (*cols_wide as usize).clamp(1, 4)
            } else {
                (*cols_wide as usize).min(2).max(1)
            };
            let rows = (cards.len() + cols - 1) / cols;
            rows as f32 * 76.0 * dp + (rows.saturating_sub(1)) as f32 * 8.0 * dp
        }
        SettingBlock::MeterBar { metrics, .. } => {
            if width < 360.0 * dp && metrics.len() >= 3 {
                68.0 * dp
            } else {
                40.0 * dp
            }
        }
        SettingBlock::KeyValueGrid { pairs } => {
            let cols = if width >= 460.0 * dp { 2 } else { 1 };
            let rows = (pairs.len() + cols - 1) / cols;
            rows as f32 * 26.0 * dp + 14.0 * dp
        }
        SettingBlock::SliderBlock { title, detail, presets, warning, .. } => {
            let mut h = 0.0;
            if !title.is_empty() {
                let (_, th) = m_text(atlas, title, 13.0 * dp, true, (width - 130.0 * dp).max(80.0 * dp), 2, req);
                h += th.max(24.0 * dp) + 4.0 * dp;
            }
            if !detail.is_empty() {
                let (_, dh) = m_text(atlas, detail, 11.5 * dp, false, width, 4, req);
                h += dh + 6.0 * dp;
            }
            h += 38.0 * dp; // draggable slider track + stepper row
            if !presets.is_empty() {
                let mut flow = FlowLayout::new(0.0, width, 0.0, 30.0 * dp, 6.0 * dp, 6.0 * dp);
                for p in presets {
                    flow.place(m_pill(atlas, &p.label, 11.5 * dp, false, dp, req));
                }
                h += 6.0 * dp + flow.bottom();
            }
            if !warning.is_empty() {
                let (_, wh) = m_text(atlas, warning, 11.0 * dp, false, width, 3, req);
                h += 6.0 * dp + wh;
            }
            h + 4.0 * dp
        }
        SettingBlock::RamBar { .. } => 26.0 * dp,
        SettingBlock::HeroHeader { thumb_id, subtitle, .. } => {
            if *thumb_id != 0 && atlas.has_thumb(*thumb_id) {
                let banner_h = (width * 0.40).clamp(110.0 * dp, 188.0 * dp);
                let (_, sh) = m_text(atlas, subtitle, 12.0 * dp, false, width, 4, req);
                banner_h + 12.0 * dp + 26.0 * dp + sh + 34.0 * dp
            } else {
                let tw = (width - 68.0 * dp).max(80.0 * dp);
                let (_, sh) = m_text(atlas, subtitle, 12.0 * dp, false, tw, 4, req);
                (sh + 52.0 * dp).max(76.0 * dp)
            }
        }
        SettingBlock::Divider { label } => {
            if label.is_empty() { 8.0 * dp } else { 26.0 * dp }
        }
    }
}

#[allow(clippy::too_many_arguments)]
fn draw_setting_block(
    ctrl: &mut UiController,
    state: &UiState,
    block: &SettingBlock,
    palette: &ThemePalette,
    r: Rect,
    dp: f32,
    hit_id: &mut u32,
    atlas: &mut TextureAtlas,
    list: &mut DrawList,
) {
    let liquid = state.skin == Skin::Liquid;
    let sub_r = if liquid { 14.0 * dp } else { 8.0 * dp };

    match block {
        SettingBlock::Banner { text, tone, btn_label, btn_action } => {
            let warn = Rgba::from_rgb_hex(0xf59e0b, 1.0);
            let (bg, border, fg) = match *tone {
                1 => (warn.with_alpha(if state.dark { 0.14 } else { 0.15 }), warn.with_alpha(0.35), palette.warning),
                2 => (palette.error.with_alpha(0.14), palette.error.with_alpha(0.38), palette.error),
                _ => (
                    palette.on_surface.with_alpha(if state.dark { 0.055 } else { 0.035 }),
                    if liquid { Rgba::TRANSPARENT } else { palette.outline.with_alpha(0.45) },
                    palette.on_surface_variant,
                ),
            };
            list.rect_bordered(r, sub_r, 2.0, bg, border, if liquid { 0.75 * dp } else { 1.0 * dp });
            let mut max_tw = r.w - 20.0 * dp;
            if !btn_label.is_empty() {
                let bw = measure_pill_w(atlas, btn_label, 11.5 * dp, false, dp);
                let br = Rect::new(r.right() - 10.0 * dp - bw, r.y + (r.h - 30.0 * dp) * 0.5, bw, 30.0 * dp);
                let hid = next_id(hit_id);
                let (p, br_d) = ctrl.push_hit_bounced(hid, br, btn_action.as_str(), true);
                draw_pill_button(state, palette, br_d, btn_label, None, PillStyle::Primary, true, p, dp, atlas, list);
                max_tw = (br.x - r.x - 18.0 * dp).max(60.0 * dp);
            }
            let (_, th) = measure_text_multiline(atlas, text, 11.5 * dp, false, max_tw, 5);
            list.text(atlas, text, r.x + 10.0 * dp, r.y + (r.h - th) * 0.5, 11.5 * dp, false, max_tw, 5, 0, fg);
        }
        SettingBlock::ActionRow { title, detail, icon, badge, buttons } => {
            let narrow = r.w < 420.0 * dp;
            let icon_w = if *icon == 255 { 0.0 } else { 24.0 * dp };
            let mut right_w = if badge.is_empty() { 0.0 } else { measure_text_w(atlas, badge, 11.0 * dp, true, 160.0 * dp).0 + 22.0 * dp };
            for b in buttons {
                let has_ico = action_button_icon(&b.action).is_some();
                right_w += measure_pill_w(atlas, &b.label, 12.0 * dp, has_ico, dp) + 6.0 * dp;
            }
            let stacked = narrow || right_w > r.w * 0.54;
            let tx = r.x + icon_w;
            let text_w = if stacked { (r.w - icon_w).max(80.0 * dp) } else { (r.w - icon_w - right_w - 10.0 * dp).max(100.0 * dp) };

            if *icon != 255 {
                list.icon(Rect::new(r.x, r.y + 3.0 * dp, 18.0 * dp, 18.0 * dp), *icon, palette.on_surface_variant);
            }
            let (_, th) = list.text(atlas, title, tx, r.y + 2.0 * dp, 13.0 * dp, true, text_w, 2, 0, palette.on_surface);
            let mut text_bottom = r.y + 2.0 * dp + th;
            if !detail.is_empty() {
                let (_, dh) = list.text(atlas, detail, tx, text_bottom + 4.0 * dp, 11.5 * dp, false, text_w, 5, 0, palette.on_surface_variant);
                text_bottom += 4.0 * dp + dh;
            }

            if stacked {
                let mut flow = FlowLayout::new(r.x, r.right(), text_bottom + 8.0 * dp, 32.0 * dp, 6.0 * dp, 6.0 * dp);
                if !badge.is_empty() {
                    let bw = measure_text_w(atlas, badge, 11.0 * dp, true, 180.0 * dp).0 + 18.0 * dp;
                    let br = flow.place(bw);
                    let b_centered = Rect::new(br.x, br.y + 4.0 * dp, br.w, 24.0 * dp);
                    draw_badge(b_centered, badge, palette.selected, palette.primary, 11.0 * dp, true, atlas, list);
                }
                for b in buttons {
                    let btn_ico = action_button_icon(&b.action);
                    let br = flow.place(measure_pill_w(atlas, &b.label, 12.0 * dp, btn_ico.is_some(), dp));
                    let hid = next_id(hit_id);
                    let (p, br_d) = ctrl.push_hit_bounced(hid, br, b.action.as_str(), b.enabled);
                    draw_pill_button(state, palette, br_d, &b.label, btn_ico, pill_style(b.style), b.enabled, p, dp, atlas, list);
                }
            } else {
                let mut rx = r.right();
                for b in buttons.iter().rev() {
                    let btn_ico = action_button_icon(&b.action);
                    let bw = measure_pill_w(atlas, &b.label, 12.0 * dp, btn_ico.is_some(), dp);
                    let br = Rect::new(rx - bw, r.y + (r.h - 34.0 * dp) * 0.5, bw, 34.0 * dp);
                    let hid = next_id(hit_id);
                    let (p, br_d) = ctrl.push_hit_bounced(hid, br, b.action.as_str(), b.enabled);
                    draw_pill_button(state, palette, br_d, &b.label, btn_ico, pill_style(b.style), b.enabled, p, dp, atlas, list);
                    rx = br.x - 6.0 * dp;
                }
                if !badge.is_empty() {
                    let bw = measure_text_w(atlas, badge, 11.0 * dp, true, 160.0 * dp).0 + 18.0 * dp;
                    let br = Rect::new(rx - bw, r.y + (r.h - 24.0 * dp) * 0.5, bw, 24.0 * dp);
                    draw_badge(br, badge, palette.selected, palette.primary, 11.0 * dp, true, atlas, list);
                }
            }
        }
        SettingBlock::ToggleRow { title, detail, checked, enabled, action, warning } => {
            let sw_w = if liquid { 48.0 * dp } else { 40.0 * dp };
            let sw_h = if liquid { 26.0 * dp } else { 24.0 * dp };
            let text_w = (r.w - sw_w - 16.0 * dp).max(80.0 * dp);
            let (_, th) = list.text(atlas, title, r.x, r.y + 2.0 * dp, 13.0 * dp, true, text_w, 2, 0, palette.on_surface);
            let mut cy = r.y + 2.0 * dp + th;
            if !detail.is_empty() {
                let (_, dh) = list.text(atlas, detail, r.x, cy + 4.0 * dp, 11.5 * dp, false, text_w, 4, 0, palette.on_surface_variant);
                cy += 4.0 * dp + dh;
            }
            let sw_y = r.y + ((cy - r.y).max(34.0 * dp) - sw_h) * 0.5;
            let sw_r = Rect::new(r.right() - sw_w, sw_y, sw_w, sw_h);
            let hid = next_id(hit_id);
            let p_sw = ctrl.push_hit(hid, Rect::new(r.x, r.y, r.w, (cy - r.y).max(36.0 * dp)), action.as_str(), *enabled);
            draw_toggle_switch(state, palette, sw_r.scale_centered(ctrl.bounce_scale(hid)), *checked, *enabled, p_sw, dp, list);

            if !warning.is_empty() {
                list.text(atlas, warning, r.x, cy + 6.0 * dp, 11.0 * dp, false, r.w, 3, 0, palette.warning);
            }
        }
        SettingBlock::ChipsRow { title, detail, warning, chips } => {
            if is_dropdown_chips(title, chips) {
                let active_lbl = chips
                    .iter()
                    .find(|c| c.selected)
                    .or_else(|| chips.first())
                    .map(|c| c.label.as_str())
                    .unwrap_or("");
                let stacked = r.w < 340.0 * dp;
                let trig_w = if stacked {
                    r.w
                } else {
                    (measure_text_w(atlas, active_lbl, 12.0 * dp, true, r.w * 0.44).0 + 38.0 * dp)
                        .clamp(108.0 * dp, (r.w * 0.48).max(118.0 * dp))
                };
                let text_w = if stacked { r.w } else { (r.w - trig_w - 12.0 * dp).max(90.0 * dp) };

                let (_, th) = list.text(atlas, title, r.x, r.y + 2.0 * dp, 13.0 * dp, true, text_w, 2, 0, palette.on_surface);
                let mut text_bottom = r.y + 2.0 * dp + th;
                if !detail.is_empty() {
                    let (_, dh) = list.text(atlas, detail, r.x, text_bottom + 4.0 * dp, 11.5 * dp, false, text_w, 4, 0, palette.on_surface_variant);
                    text_bottom += 4.0 * dp + dh;
                }

                let trig_h = if stacked { 36.0 * dp } else { 34.0 * dp };
                let trig_r = if stacked {
                    Rect::new(r.x, text_bottom + 8.0 * dp, r.w, trig_h)
                } else {
                    let row_h = (text_bottom - r.y).max(38.0 * dp);
                    Rect::new(r.right() - trig_w, r.y + (row_h - trig_h) * 0.5, trig_w, trig_h)
                };

                let hid = next_id(hit_id);
                let is_open = ctrl.open_dropdown_id == Some(hid);
                let any_enabled = chips.iter().any(|c| c.enabled);
                let (p, trig_d) = ctrl.push_hit_bounced(hid, trig_r, format!("dropdown.toggle:{hid}"), any_enabled);
                let rad = if liquid { trig_d.h * 0.5 } else { 10.0 * dp };
                if liquid {
                    let tint = if is_open {
                        palette.primary.with_alpha(if state.dark { 0.24 } else { 0.14 })
                    } else if p > 0.01 {
                        palette.on_surface.with_alpha(if state.dark { 0.14 } else { 0.09 })
                    } else {
                        palette.on_surface.with_alpha(if state.dark { 0.07 } else { 0.045 })
                    };
                    let boost = if is_open { 0.55 } else if p > 0.01 { 0.70 } else { 0.0 };
                    list.glass(glass_spec(state, palette, trig_d, rad, 2.0, 0.85, tint, boost));
                } else {
                    let bg = if is_open {
                        palette.primary.with_alpha(0.16)
                    } else {
                        palette.on_surface.with_alpha(if state.dark { 0.08 } else { 0.05 })
                    };
                    let bd = if is_open { palette.primary.with_alpha(0.65) } else { palette.outline };
                    list.rect_bordered(trig_d, rad, 2.0, bg, bd, 1.0 * dp);
                }

                let fg = if !any_enabled {
                    palette.on_surface_variant.with_alpha(0.45)
                } else if is_open {
                    palette.primary
                } else {
                    palette.on_surface
                };
                let chev = if is_open { "▴" } else { "▾" };
                let chev_w = 18.0 * dp;
                let lbl_max_w = (trig_d.w - 13.0 * dp - chev_w - 8.0 * dp).max(32.0 * dp);
                let (_, lh) = measure_text_w(atlas, active_lbl, 12.0 * dp, true, lbl_max_w);
                list.text(
                    atlas,
                    active_lbl,
                    trig_d.x + 13.0 * dp,
                    trig_d.y + (trig_d.h - lh) * 0.5,
                    12.0 * dp,
                    true,
                    lbl_max_w,
                    1,
                    0,
                    fg,
                );
                let (_, ch_h) = measure_text_w(atlas, chev, 12.5 * dp, true, chev_w);
                list.text(
                    atlas,
                    chev,
                    trig_d.right() - chev_w - 6.0 * dp,
                    trig_d.y + (trig_d.h - ch_h) * 0.5,
                    12.5 * dp,
                    true,
                    chev_w,
                    1,
                    1,
                    if is_open { palette.primary } else { palette.on_surface_variant },
                );

                if is_open {
                    ctrl.active_dropdown = Some(OpenDropdown {
                        anchor: trig_r,
                        items: chips.clone(),
                    });
                }

                let bottom_y = if stacked { trig_r.bottom() } else { text_bottom.max(trig_r.bottom()) };
                if !warning.is_empty() {
                    list.text(atlas, warning, r.x, bottom_y + 6.0 * dp, 11.0 * dp, false, r.w, 3, 0, palette.warning);
                }
                return;
            }
            let mut cy = r.y;
            if !title.is_empty() {
                let (_, th) = list.text(atlas, title, r.x, cy, 13.0 * dp, true, r.w, 2, 0, palette.on_surface);
                cy += th + 3.0 * dp;
            }
            if !detail.is_empty() {
                let (_, dh) = list.text(atlas, detail, r.x, cy, 11.5 * dp, false, r.w, 4, 0, palette.on_surface_variant);
                cy += dh + 6.0 * dp;
            }
            if !chips.is_empty() {
                let mut flow = FlowLayout::new(r.x, r.right(), cy, 32.0 * dp, 6.0 * dp, 6.0 * dp);
                for ch in chips {
                    let cw = measure_pill_w(atlas, &ch.label, 11.5 * dp, false, dp);
                    let cr = flow.place(cw);
                    let hid = next_id(hit_id);
                    let (p, cr_d) = ctrl.push_hit_bounced(hid, cr, ch.action.as_str(), ch.enabled);
                    if ch.progress >= 0 {
                        let frac = (ch.progress.clamp(0, 100) as f32) / 100.0;
                        let rad = if liquid { cr_d.h * 0.5 } else { 10.0 * dp };
                        list.rect_bordered(cr_d, rad, 2.0, palette.on_surface.with_alpha(0.06), palette.primary.with_alpha(0.65), 1.0 * dp);
                        if frac > 0.01 {
                            list.rect_rounded(Rect::new(cr_d.x, cr_d.y, cr_d.w * frac, cr_d.h), rad, 2.0, palette.primary.with_alpha(0.28));
                        }
                        let (_, th) = measure_text_w(atlas, &ch.label, 11.5 * dp, true, cr_d.w - 12.0 * dp);
                        list.text(atlas, &ch.label, cr_d.x + 6.0 * dp, cr_d.y + (cr_d.h - th) * 0.5, 11.5 * dp, true, cr_d.w - 12.0 * dp, 1, 1, palette.primary);
                    } else {
                        draw_pill_button(
                            state,
                            palette,
                            cr_d,
                            &ch.label,
                            None,
                            if ch.selected { PillStyle::Selected } else { PillStyle::Normal },
                            ch.enabled,
                            p,
                            dp,
                            atlas,
                            list,
                        );
                    }
                }
                cy = flow.bottom() + 4.0 * dp;
            }
            if !warning.is_empty() {
                list.text(atlas, warning, r.x, cy + 2.0 * dp, 11.0 * dp, false, r.w, 3, 0, palette.warning);
            }
        }
        SettingBlock::OptionCards { cols_wide, cards } => {
            if cards.is_empty() {
                return;
            }
            let cols = if r.w >= 540.0 * dp {
                (*cols_wide as usize).clamp(1, 4)
            } else {
                (*cols_wide as usize).min(2).max(1)
            };
            let gap = 8.0 * dp;
            let cw = (r.w - gap * (cols.saturating_sub(1) as f32)) / (cols as f32);
            let ch = 76.0 * dp;
            let rad = if liquid { 18.0 * dp } else { 10.0 * dp };
            for (i, card) in cards.iter().enumerate() {
                let col = i % cols;
                let row = i / cols;
                let cr_raw = Rect::new(r.x + (col as f32) * (cw + gap), r.y + (row as f32) * (ch + gap), cw, ch);
                let hid = next_id(hit_id);
                let (p, cr) = ctrl.push_hit_bounced(hid, cr_raw, card.action.as_str(), true);
                let fill = if card.selected {
                    palette.primary.with_alpha(if state.dark { 0.22 } else { 0.13 })
                } else {
                    palette.on_surface.with_alpha(if state.dark { 0.065 } else { 0.04 })
                };
                let border = if card.selected {
                    palette.primary.with_alpha(if liquid { 0.72 } else { 1.0 })
                } else if liquid {
                    Rgba::WHITE.with_alpha(if state.dark { 0.10 } else { 0.45 })
                } else {
                    palette.outline.with_alpha(0.55)
                };
                if liquid {
                    list.glass(glass_spec(state, palette, cr, rad, 4.0, 0.68, fill, p));
                    list.rect_bordered(cr, rad, 4.0, Rgba::TRANSPARENT, border, if card.selected { 1.4 * dp } else { 0.9 * dp });
                } else {
                    list.rect_bordered(cr, rad, 2.0, boost_col(fill, p), border, if card.selected { 1.5 * dp } else { 0.85 * dp });
                }

                let ix = cr.x + 11.0 * dp;
                let mut max_tw = cr.w - 22.0 * dp;
                if !card.tag.is_empty() {
                    let tw_tag = measure_text_w(atlas, &card.tag, 9.5 * dp, true, 72.0 * dp).0 + 12.0 * dp;
                    let tr = Rect::new(cr.right() - 8.0 * dp - tw_tag, cr.y + 8.0 * dp, tw_tag, 18.0 * dp);
                    let (tbg, tfg) = if card.selected || card.highlighted_tag {
                        (palette.primary, palette.on_primary)
                    } else {
                        (palette.selected, palette.on_surface_variant)
                    };
                    draw_badge(tr, &card.tag, tbg, tfg, 9.5 * dp, true, atlas, list);
                    max_tw = (tr.x - ix - 4.0 * dp).max(36.0 * dp);
                }
                list.text(atlas, &card.title, ix, cr.y + 9.0 * dp, 12.5 * dp, true, max_tw, 1, 0, palette.on_surface);
                list.text(atlas, &card.summary, ix, cr.y + 32.0 * dp, 10.5 * dp, false, cr.w - 22.0 * dp, 2, 0, palette.on_surface_variant);
            }
        }
        SettingBlock::MeterBar { metrics, toggle_label, toggle_action } => {
            list.rect_bordered(
                r,
                sub_r,
                2.0,
                palette.on_surface.with_alpha(if state.dark { 0.05 } else { 0.035 }),
                if liquid { Rgba::TRANSPARENT } else { palette.outline.with_alpha(0.45) },
                1.0 * dp,
            );
            let mut x = r.x + 10.0 * dp;
            let row_y = r.y + if r.h > 50.0 * dp { 14.0 * dp } else { r.h * 0.5 };
            for m in metrics {
                let (lw, lh) = measure_text_w(atlas, &m.label, 11.0 * dp, false, 64.0 * dp);
                list.text(atlas, &m.label, x, row_y - lh * 0.5, 11.0 * dp, false, 64.0 * dp, 1, 0, palette.on_surface_variant);
                x += lw + 4.0 * dp;
                for seg in 0..4u8 {
                    let sr = Rect::new(x, row_y - 3.0 * dp, 10.0 * dp, 6.0 * dp);
                    let col = if seg >= m.level {
                        palette.on_surface.with_alpha(0.14)
                    } else if m.warn_high && seg >= 2 {
                        palette.error
                    } else {
                        palette.primary
                    };
                    list.rect_rounded(sr, 2.5 * dp, 2.0, col);
                    x += 12.5 * dp;
                }
                x += 10.0 * dp;
            }
            if !toggle_label.is_empty() {
                let bw = measure_text_w(atlas, toggle_label, 11.5 * dp, true, 160.0 * dp).0 + 18.0 * dp;
                let br = if r.h > 50.0 * dp {
                    Rect::new(r.x + 10.0 * dp, r.bottom() - 32.0 * dp, bw, 26.0 * dp)
                } else {
                    Rect::new(r.right() - 8.0 * dp - bw, r.y + (r.h - 28.0 * dp) * 0.5, bw, 28.0 * dp)
                };
                let hid = next_id(hit_id);
                let (p, br_d) = ctrl.push_hit_bounced(hid, br, toggle_action.as_str(), true);
                draw_pill_button(state, palette, br_d, toggle_label, None, PillStyle::Selected, true, p, dp, atlas, list);
            }
        }
        SettingBlock::KeyValueGrid { pairs } => {
            list.rect_bordered(
                r,
                sub_r,
                2.0,
                palette.on_surface.with_alpha(if state.dark { 0.05 } else { 0.03 }),
                if liquid { Rgba::TRANSPARENT } else { palette.outline.with_alpha(0.42) },
                1.0 * dp,
            );
            let cols: usize = if r.w >= 460.0 * dp { 2 } else { 1 };
            let gap = 14.0 * dp;
            let cw = (r.w - 20.0 * dp - gap * (cols.saturating_sub(1) as f32)) / (cols as f32);
            for (i, (k, v)) in pairs.iter().enumerate() {
                let col = i % cols;
                let row = i / cols;
                let px = r.x + 10.0 * dp + (col as f32) * (cw + gap);
                let py = r.y + 8.0 * dp + (row as f32) * 26.0 * dp;
                let kw = cw * 0.44;
                list.text(atlas, k, px, py, 11.5 * dp, false, kw, 1, 0, palette.on_surface_variant);
                list.text(atlas, v, px + kw, py, 11.5 * dp, true, cw - kw, 1, 2, palette.on_surface);
            }
        }
        SettingBlock::SliderBlock {
            id,
            title,
            detail,
            value,
            min,
            max,
            step,
            value_text,
            unit,
            action_prefix,
            edit_action,
            presets,
            warning,
        } => {
            let mut cy = r.y;
            let stepper_w = if !edit_action.is_empty() { 134.0 * dp } else { 112.0 * dp };
            let title_w = (r.w - stepper_w - 8.0 * dp).max(80.0 * dp);

            // Track rect & live drag value
            let track_y_est = {
                let mut ty = cy;
                if !title.is_empty() {
                    let (_, th) = measure_text_multiline(atlas, title, 13.0 * dp, true, title_w, 2);
                    ty += th.max(24.0 * dp) + 4.0 * dp;
                }
                if !detail.is_empty() {
                    let (_, dh) = measure_text_multiline(atlas, detail, 11.5 * dp, false, r.w, 4);
                    ty += dh + 6.0 * dp;
                }
                ty
            };

            let track_rect = Rect::new(r.x + 10.0 * dp, track_y_est + 6.0 * dp, (r.w - 20.0 * dp).max(60.0 * dp), 24.0 * dp);
            let hit_rect = Rect::new(r.x, track_y_est - 2.0 * dp, r.w, 40.0 * dp);
            let dragged = ctrl.push_slider(*id, track_rect, hit_rect, *min, *max, *step, action_prefix.as_str());
            let disp_val = dragged.unwrap_or(*value);
            let disp_str = if dragged.is_some() || value_text.is_empty() {
                format!("{disp_val}{unit}")
            } else {
                value_text.clone()
            };

            // Header row: Title on left + [- | Value | +] stepper pill on right
            if !title.is_empty() {
                let (_, th) = list.text(atlas, title, r.x, cy + 2.0 * dp, 13.0 * dp, true, title_w, 2, 0, palette.on_surface);

                // Stepper pill
                let st_r = Rect::new(r.right() - stepper_w, cy - 2.0 * dp, stepper_w, 28.0 * dp);
                list.rect_bordered(
                    st_r,
                    14.0 * dp,
                    2.0,
                    palette.on_surface.with_alpha(if state.dark { 0.09 } else { 0.055 }),
                    if liquid { Rgba::WHITE.with_alpha(if state.dark { 0.12 } else { 0.45 }) } else { palette.outline.with_alpha(0.55) },
                    0.85 * dp,
                );
                let btn_w = 28.0 * dp;
                let dec_r = Rect::new(st_r.x, st_r.y, btn_w, st_r.h);
                let inc_r = Rect::new(st_r.right() - btn_w, st_r.y, btn_w, st_r.h);
                let mid_r = Rect::new(dec_r.right(), st_r.y, (inc_r.x - dec_r.right()).max(30.0 * dp), st_r.h);

                let can_dec = disp_val > *min;
                let can_inc = disp_val < *max;
                let prev_val = (disp_val - *step).clamp(*min, *max);
                let next_val = (disp_val + *step).clamp(*min, *max);

                let hid_d = next_id(hit_id);
                let (_, dec_d) = ctrl.push_hit_bounced(hid_d, dec_r, format!("{action_prefix}:{prev_val}"), can_dec);
                list.text(atlas, "−", dec_d.x, dec_d.y + 5.0 * dp, 13.0 * dp, true, dec_d.w, 1, 1, palette.on_surface.with_alpha(if can_dec { 1.0 } else { 0.35 }));

                let hid_i = next_id(hit_id);
                let (_, inc_d) = ctrl.push_hit_bounced(hid_i, inc_r, format!("{action_prefix}:{next_val}"), can_inc);
                list.text(atlas, "+", inc_d.x, inc_d.y + 5.0 * dp, 13.0 * dp, true, inc_d.w, 1, 1, palette.on_surface.with_alpha(if can_inc { 1.0 } else { 0.35 }));

                if !edit_action.is_empty() {
                    let hid_e = next_id(hit_id);
                    ctrl.push_hit(hid_e, mid_r, edit_action.as_str(), true);
                }
                let (_, vh) = measure_text_w(atlas, &disp_str, 11.5 * dp, true, mid_r.w);
                list.text(
                    atlas,
                    &disp_str,
                    mid_r.x,
                    mid_r.y + (mid_r.h - vh) * 0.5,
                    11.5 * dp,
                    true,
                    mid_r.w,
                    1,
                    1,
                    if dragged.is_some() || !edit_action.is_empty() { palette.primary } else { palette.on_surface },
                );

                cy += th.max(24.0 * dp) + 4.0 * dp;
            }

            if !detail.is_empty() {
                let _ = list.text(atlas, detail, r.x, cy, 11.5 * dp, false, r.w, 4, 0, palette.on_surface_variant);
            }

            // Draw draggable slider track + thumb
            draw_slider_track(state, palette, track_rect, disp_val, *min, *max, dragged.is_some(), dp, list);
            cy = track_y_est + 38.0 * dp;

            // Quick preset chips
            if !presets.is_empty() {
                let mut flow = FlowLayout::new(r.x, r.right(), cy + 6.0 * dp, 30.0 * dp, 6.0 * dp, 6.0 * dp);
                for pr in presets {
                    let pw = measure_pill_w(atlas, &pr.label, 11.5 * dp, false, dp);
                    let pr_r = flow.place(pw);
                    let hid = next_id(hit_id);
                    let (p, pr_d) = ctrl.push_hit_bounced(hid, pr_r, pr.action.as_str(), pr.enabled);
                    draw_pill_button(
                        state,
                        palette,
                        pr_d,
                        &pr.label,
                        None,
                        if pr.selected { PillStyle::Selected } else { PillStyle::Normal },
                        pr.enabled,
                        p,
                        dp,
                        atlas,
                        list,
                    );
                }
                cy = flow.bottom();
            }

            if !warning.is_empty() {
                list.text(atlas, warning, r.x, cy + 6.0 * dp, 11.0 * dp, false, r.w, 3, 0, palette.warning);
            }
        }
        SettingBlock::RamBar { used_pct, alloc_pct, over_avail, left_text, right_text } => {
            let rad = 7.0 * dp;
            list.rect_bordered(r, rad, 2.0, Rgba::from_rgb_hex(0x232830, 1.0), palette.outline.with_alpha(0.65), 1.0 * dp);
            let used_w = (r.w * used_pct.clamp(0.0, 1.0)).max(0.0);
            if used_w > 1.0 {
                list.rect_rounded(Rect::new(r.x, r.y, used_w, r.h), rad, 2.0, Rgba::from_rgb_hex(0x6b7280, 0.85));
            }
            let alloc_w = (r.w * alloc_pct.clamp(0.0, (1.0 - used_pct).max(0.0))).max(0.0);
            if alloc_w > 1.0 {
                let acol = if *over_avail {
                    Rgba::from_rgb_hex(0xd97706, 0.92)
                } else {
                    palette.primary.with_alpha(0.88)
                };
                list.rect_rounded(Rect::new(r.x + used_w, r.y, alloc_w, r.h), 3.0 * dp, 2.0, acol);
            }
            let fg = Rgba::from_rgb_hex(0xf8fafc, 1.0);
            let (_, th) = measure_text_w(atlas, left_text, 11.0 * dp, true, r.w * 0.58);
            let ty = r.y + (r.h - th) * 0.5;
            list.text(atlas, left_text, r.x + 8.0 * dp, ty, 11.0 * dp, true, r.w * 0.58, 1, 0, fg);
            list.text(atlas, right_text, r.x + r.w * 0.52, ty, 11.0 * dp, true, r.w * 0.48 - 8.0 * dp, 1, 2, fg);
        }
        SettingBlock::HeroHeader { icon, thumb_id, title, subtitle, badge } => {
            if *thumb_id != 0 && atlas.has_thumb(*thumb_id) {
                let banner_h = (r.w * 0.40).clamp(110.0 * dp, 188.0 * dp);
                let br = Rect::new(r.x, r.y, r.w, banner_h);
                list.thumb(br, *thumb_id, Rgba::WHITE, sub_r, 2.0, true);
                let mut cy = br.bottom() + 10.0 * dp;
                let (_, th) = list.text(atlas, title, r.x, cy, 16.0 * dp, true, r.w, 1, 0, palette.on_surface);
                cy += th + 4.0 * dp;
                if !subtitle.is_empty() {
                    let (_, sh) = list.text(atlas, subtitle, r.x, cy, 12.0 * dp, false, r.w, 4, 0, palette.on_surface_variant);
                    cy += sh + 6.0 * dp;
                }
                if !badge.is_empty() {
                    let bw = measure_text_w(atlas, badge, 11.0 * dp, true, r.w).0 + 18.0 * dp;
                    draw_badge(Rect::new(r.x, cy, bw, 22.0 * dp), badge, palette.selected, palette.primary, 11.0 * dp, true, atlas, list);
                }
            } else {
                let isz = 52.0 * dp;
                let is_color = *icon == icon_id::POCKET_LAUNCHER || *icon == icon_id::TERRARIA_LOGO || *icon == icon_id::TML_LOGO;
                list.icon(Rect::new(r.x, r.y + 4.0 * dp, isz, isz), *icon, if is_color { Rgba::WHITE } else { palette.primary });
                let tx = r.x + isz + 14.0 * dp;
                let tw = (r.right() - tx).max(80.0 * dp);
                let (_, th) = list.text(atlas, title, tx, r.y + 2.0 * dp, 16.0 * dp, true, tw, 1, 0, palette.on_surface);
                let mut cy = r.y + 4.0 * dp + th;
                if !subtitle.is_empty() {
                    let (_, sh) = list.text(atlas, subtitle, tx, cy, 12.0 * dp, false, tw, 4, 0, palette.on_surface_variant);
                    cy += sh + 6.0 * dp;
                }
                if !badge.is_empty() {
                    let bw = measure_text_w(atlas, badge, 11.0 * dp, true, tw).0 + 18.0 * dp;
                    draw_badge(Rect::new(tx, cy, bw, 22.0 * dp), badge, palette.selected, palette.primary, 11.0 * dp, true, atlas, list);
                }
            }
        }
        SettingBlock::Divider { label } => {
            let line_y = r.y + 3.0 * dp;
            list.rect_rounded(Rect::new(r.x, line_y, r.w, 1.0 * dp), 0.5, 2.0, palette.outline.with_alpha(0.35));
            if !label.is_empty() {
                list.text(atlas, label, r.x, line_y + 6.0 * dp, 12.0 * dp, true, r.w, 1, 0, palette.primary);
            }
        }
    }
}

// ---------------------------------------------------------------------------
// 2. Controls Pack Library & Live 16:9 Control Canvas Preview
// ---------------------------------------------------------------------------

#[allow(clippy::too_many_arguments)]
pub fn build_controls(
    ctrl: &mut UiController,
    state: &UiState,
    co: &ControlsState,
    palette: &ThemePalette,
    body_rect: Rect,
    portrait: bool,
    dp: f32,
    atlas: &mut TextureAtlas,
    list: &mut DrawList,
) -> f32 {
    let liquid = state.skin == Skin::Liquid;
    let card_r = if liquid { 22.0 * dp } else { 12.0 * dp };
    let power = if liquid { 4.0 } else { 2.0 };
    let start_y = body_rect.y - ctrl.scroll_y;
    let mut y = start_y;

    // Top Pack Selector Bar (or side column on wide screens)
    let wide = !portrait && body_rect.w >= 680.0 * dp;
    let mut flow = FlowLayout::new(body_rect.x + 12.0 * dp, body_rect.right() - 12.0 * dp, y + 10.0 * dp, 34.0 * dp, 6.0 * dp, 6.0 * dp);
    let r_new = flow.place(measure_pill_w(atlas, &co.s_new, 12.0 * dp, true, dp));
    let r_imp = flow.place(measure_pill_w(atlas, &co.s_import, 12.0 * dp, true, dp));
    let mut pack_rects = Vec::with_capacity(co.packs.len());
    for pack in &co.packs {
        let lbl = if pack.active { format!("✓ {}", pack.name) } else { pack.name.clone() };
        pack_rects.push((flow.place(measure_pill_w(atlas, &lbl, 12.0 * dp, false, dp)), lbl));
    }
    let bar_h = (flow.bottom() - y) + 10.0 * dp;
    let bar_r = Rect::new(body_rect.x, y, body_rect.w, bar_h);
    list.glass(glass_spec(state, palette, bar_r, card_r, power, 0.9, Rgba::TRANSPARENT, 0.0));

    let p = ctrl.push_hit(5000, r_new, "controls.new", !co.busy);
    draw_pill_button(state, palette, r_new, &co.s_new, Some(icon_id::PLUS), PillStyle::Primary, !co.busy, p, dp, atlas, list);
    let p = ctrl.push_hit(5001, r_imp, "controls.import", !co.busy);
    draw_pill_button(state, palette, r_imp, &co.s_import, Some(icon_id::FOLDER), PillStyle::Normal, !co.busy, p, dp, atlas, list);
    for (i, (pack, (pr, lbl))) in co.packs.iter().zip(pack_rects.iter()).enumerate() {
        let p = ctrl.push_hit(5010 + i as u32, *pr, format!("controls.select:{}", pack.id), !co.busy);
        draw_pill_button(
            state,
            palette,
            *pr,
            lbl,
            None,
            if pack.selected { PillStyle::Selected } else { PillStyle::Normal },
            !co.busy,
            p,
            dp,
            atlas,
            list,
        );
    }
    y += bar_h + 10.0 * dp;

    if !co.error.is_empty() {
        let er = Rect::new(body_rect.x, y, body_rect.w, 64.0 * dp);
        list.glass(glass_spec(state, palette, er, card_r, power, 0.9, Rgba::TRANSPARENT, 0.0));
        let rw = measure_pill_w(atlas, &co.s_refresh, 12.0 * dp, true, dp);
        let rr = Rect::new(er.right() - 14.0 * dp - rw, er.y + 15.0 * dp, rw, 34.0 * dp);
        let p = ctrl.push_hit(5200, rr, "controls.refresh", true);
        draw_pill_button(state, palette, rr, &co.s_refresh, Some(icon_id::RESET), PillStyle::Primary, true, p, dp, atlas, list);
        list.text(atlas, &co.error, er.x + 14.0 * dp, er.y + 18.0 * dp, 12.5 * dp, false, (rr.x - er.x - 24.0 * dp).max(80.0 * dp), 2, 0, palette.error);
        return (er.bottom() - start_y) + 14.0 * dp;
    }

    if co.selected_id.is_empty() {
        let er = Rect::new(body_rect.x, y, body_rect.w, 170.0 * dp);
        draw_empty_state(state, palette, er, icon_id::LAYOUT, &co.s_header, &co.s_empty, dp, atlas, list);
        return (er.bottom() - start_y) + 14.0 * dp;
    }

    // Detail Split: Metadata card + Live 16:9 OpenGL ES 3.0 Control Canvas
    let pad = 14.0 * dp;
    let gap = 10.0 * dp;
    let (meta_r, canvas_box_r) = if wide {
        let meta_w = (body_rect.w * 0.36).clamp(220.0 * dp, 310.0 * dp);
        let cw = body_rect.w - meta_w - gap;
        let canvas_h = (cw * 9.0 / 16.0).clamp(180.0 * dp, 360.0 * dp);
        let h = canvas_h.max(310.0 * dp) + 52.0 * dp;
        (
            Rect::new(body_rect.x, y, meta_w, h),
            Rect::new(body_rect.x + meta_w + gap, y, cw, h),
        )
    } else {
        let canvas_h = (body_rect.w * 9.0 / 16.0).clamp(160.0 * dp, 300.0 * dp) + 56.0 * dp;
        let meta_h = 264.0 * dp;
        (
            Rect::new(body_rect.x, y + canvas_h + gap, body_rect.w, meta_h),
            Rect::new(body_rect.x, y, body_rect.w, canvas_h),
        )
    };

    // --- 16:9 Live Control Canvas Card ---
    list.glass(glass_spec(state, palette, canvas_box_r, card_r, power, 0.9, Rgba::TRANSPARENT, 0.0));
    let avail_w = canvas_box_r.w - pad * 2.0;
    let avail_h = (canvas_box_r.h - pad * 2.0 - 44.0 * dp).max(120.0 * dp);
    let mut cw = avail_w;
    let mut ch = cw * 9.0 / 16.0;
    if ch > avail_h {
        ch = avail_h;
        cw = ch * 16.0 / 9.0;
    }
    let canvas_r = Rect::new(
        canvas_box_r.x + (canvas_box_r.w - cw) * 0.5,
        canvas_box_r.y + pad,
        cw,
        ch,
    );
    draw_control_canvas(state, co, palette, canvas_r, dp, atlas, list);

    // Bottom Action Row inside Canvas Card (Apply / Export / Copy / Delete)
    let act_y = canvas_box_r.bottom() - pad - 34.0 * dp;
    let mut aflow = FlowLayout::new(canvas_box_r.x + pad, canvas_box_r.right() - pad, act_y, 34.0 * dp, 8.0 * dp, 6.0 * dp);
    let r_app = aflow.place(measure_pill_w(atlas, &co.s_apply, 12.0 * dp, true, dp));
    let r_exp = aflow.place(measure_pill_w(atlas, &co.s_export, 12.0 * dp, true, dp));
    let r_cpy = aflow.place(measure_pill_w(atlas, &co.s_copy, 12.0 * dp, true, dp));
    let r_del = aflow.place(measure_pill_w(atlas, &co.s_delete, 12.0 * dp, true, dp));

    let apply_act = format!("confirm:controls.apply:{}\x1f{}\x1f{}\x1f{}\x1f0", co.selected_id, co.selected_title, co.s_apply_confirm, co.s_apply);
    let p = ctrl.push_hit(5210, r_app, apply_act, !co.busy);
    draw_pill_button(state, palette, r_app, &co.s_apply, Some(icon_id::CHECK), PillStyle::Primary, !co.busy, p, dp, atlas, list);
    let p = ctrl.push_hit(5211, r_exp, format!("controls.export:{}", co.selected_id), !co.busy);
    draw_pill_button(state, palette, r_exp, &co.s_export, Some(icon_id::EXPORT), PillStyle::Normal, !co.busy, p, dp, atlas, list);
    let p = ctrl.push_hit(5212, r_cpy, format!("controls.copy:{}", co.selected_id), !co.busy);
    draw_pill_button(state, palette, r_cpy, &co.s_copy, Some(icon_id::COPY), PillStyle::Normal, !co.busy, p, dp, atlas, list);
    let del_act = format!("confirm:controls.delete:{}\x1f{}\x1f{}\x1f{}\x1f1", co.selected_id, co.selected_title, co.s_delete_confirm, co.s_delete);
    let p = ctrl.push_hit(5213, r_del, del_act, !co.busy);
    draw_pill_button(state, palette, r_del, &co.s_delete, Some(icon_id::TRASH), PillStyle::Destructive, !co.busy, p, dp, atlas, list);

    // --- Metadata & Texture Settings Card ---
    list.glass(glass_spec(state, palette, meta_r, card_r, power, 0.95, Rgba::TRANSPARENT, 0.0));
    let mx = meta_r.x + pad;
    let mw = meta_r.w - pad * 2.0;
    let mut my = meta_r.y + pad;

    let is_active = co.selected_id == co.active_id;
    let badge_w = if is_active { measure_text_w(atlas, &co.s_applied, 10.5 * dp, true, 90.0 * dp).0 + 16.0 * dp } else { 0.0 };
    let (_, th) = list.text(atlas, &co.selected_title, mx, my, 15.0 * dp, true, (mw - badge_w - 6.0 * dp).max(60.0 * dp), 1, 0, palette.on_surface);
    if is_active {
        draw_badge(
            Rect::new(meta_r.right() - pad - badge_w, my, badge_w, 22.0 * dp),
            &co.s_applied,
            palette.selected,
            palette.primary,
            10.5 * dp,
            true,
            atlas,
            list,
        );
    }
    my += th.max(22.0 * dp) + 4.0 * dp;
    let (_, mh) = list.text(atlas, &co.selected_meta, mx, my, 11.5 * dp, false, mw, 2, 0, palette.on_surface_variant);
    my += mh + 10.0 * dp;

    // Control texture selector
    list.text(atlas, &co.s_tex_label, mx, my, 12.0 * dp, true, mw, 1, 0, palette.on_surface);
    my += 20.0 * dp;
    let mut tflow = FlowLayout::new(mx, mx + mw, my, 30.0 * dp, 6.0 * dp, 6.0 * dp);
    let r_td = tflow.place(measure_pill_w(atlas, &co.s_tex_drawn, 11.5 * dp, false, dp));
    let r_tp = tflow.place(measure_pill_w(atlas, &co.s_tex_pe, 11.5 * dp, false, dp));
    let p = ctrl.push_hit(5220, r_td, "controls.texture:drawn", !co.busy);
    draw_pill_button(state, palette, r_td, &co.s_tex_drawn, None, if !co.texture_is_pe { PillStyle::Selected } else { PillStyle::Normal }, !co.busy, p, dp, atlas, list);
    let p = ctrl.push_hit(5221, r_tp, "controls.texture:pe", !co.busy && co.can_pe);
    draw_pill_button(state, palette, r_tp, &co.s_tex_pe, None, if co.texture_is_pe && co.can_pe { PillStyle::Selected } else { PillStyle::Normal }, !co.busy && co.can_pe, p, dp, atlas, list);
    my = tflow.bottom() + 12.0 * dp;

    // Show game background switch
    let sw_w = if state.skin == Skin::Liquid { 48.0 * dp } else { 40.0 * dp };
    let sw_h = if state.skin == Skin::Liquid { 26.0 * dp } else { 24.0 * dp };
    let sw_r = Rect::new(mx + mw - sw_w, my, sw_w, sw_h);
    let p_sw = ctrl.push_hit(5222, Rect::new(mx, my - 4.0 * dp, mw, 34.0 * dp), "controls.toggleBg", true);
    list.text(atlas, &co.s_bg_label, mx, my + 4.0 * dp, 12.0 * dp, false, mw - sw_w - 8.0 * dp, 1, 0, palette.on_surface);
    draw_toggle_switch(state, palette, sw_r, co.show_bg, true, p_sw, dp, list);
    my += 34.0 * dp;

    // Notes row (tap for full info modal)
    let notes_r = Rect::new(mx, my, mw, 34.0 * dp);
    let p = ctrl.push_hit(5223, notes_r, format!("info:{}\x1f{}", co.s_notes_label, co.selected_notes_full), true);
    draw_pill_button(state, palette, notes_r, &co.s_notes_label, Some(icon_id::INFO), PillStyle::Normal, true, p, dp, atlas, list);
    my += 42.0 * dp;

    list.text(atlas, &co.s_hint, mx, my, 11.0 * dp, false, mw, 3, 0, palette.on_surface_variant);

    let bottom = meta_r.bottom().max(canvas_box_r.bottom());
    (bottom - start_y) + 14.0 * dp
}

fn draw_control_canvas(
    _state: &UiState,
    co: &ControlsState,
    palette: &ThemePalette,
    canvas_r: Rect,
    dp: f32,
    atlas: &mut TextureAtlas,
    list: &mut DrawList,
) {
    let rad = 10.0 * dp;
    list.rect_bordered(canvas_r, rad, 2.0, Rgba::from_rgb_hex(0x07090c, 1.0), palette.outline.with_alpha(0.75), 1.2 * dp);
    list.push_scissor(canvas_r);

    if co.show_bg && atlas.has_thumb(co.bg_thumb_id) {
        list.thumb(canvas_r, co.bg_thumb_id, Rgba::WHITE, rad, 2.0, true);
        list.rect_rounded(canvas_r, rad, 2.0, Rgba::from_argb_hex(0x48142032));
    } else {
        // Subtle 10x10 preview grid
        let gcol = Rgba::WHITE.with_alpha(0.06);
        for i in 1..10 {
            let fx = i as f32 / 10.0;
            list.rect_rounded(Rect::new(canvas_r.x + canvas_r.w * fx, canvas_r.y, 1.0, canvas_r.h), 0.0, 2.0, gcol);
            list.rect_rounded(Rect::new(canvas_r.x, canvas_r.y + canvas_r.h * fx, canvas_r.w, 1.0), 0.0, 2.0, gcol);
        }
    }

    for node in &co.nodes {
        let nw = (node.w * canvas_r.w).max(6.0 * dp);
        let nh = (node.h * canvas_r.h).max(6.0 * dp);
        let nx = canvas_r.x + node.x * canvas_r.w - nw * 0.5;
        let ny = canvas_r.y + node.y * canvas_r.h - nh * 0.5;
        let nr = Rect::new(nx, ny, nw, nh);
        let alpha = node.opacity.clamp(0.15, 1.0);
        let nrad = if node.is_rect { (4.0 * dp).min(nh * 0.25) } else { nw.min(nh) * 0.5 };

        if node.thumb_id != 0 && atlas.has_thumb(node.thumb_id) {
            list.thumb(nr, node.thumb_id, Rgba(1.0, 1.0, 1.0, alpha), 0.0, 2.0, false);
        } else {
            let bg = Rgba::from_argb_hex(node.bg_argb);
            let st = Rgba::from_argb_hex(node.stroke_argb);
            list.rect_bordered(
                nr,
                nrad,
                2.0,
                bg.with_alpha(bg.3 * alpha),
                st.with_alpha(st.3 * alpha),
                1.2 * dp,
            );
            if node.kind == 0 {
                // Joystick inner knob
                let ks = nw.min(nh) * node.knob_ratio.clamp(0.2, 0.75);
                let kr = center_square(nr, ks);
                list.rect_rounded(kr, ks * 0.5, 2.0, Rgba::WHITE.with_alpha(0.55 * alpha));
            } else if !node.label.is_empty() {
                let fpx = (nh * 0.30).clamp(7.0 * dp, 12.0 * dp);
                let (_, th) = measure_text_w(atlas, &node.label, fpx, true, nw - 4.0 * dp);
                list.text(
                    atlas,
                    &node.label,
                    nr.x + 2.0 * dp,
                    nr.y + (nr.h - th) * 0.5,
                    fpx,
                    true,
                    (nw - 4.0 * dp).max(8.0),
                    1,
                    1,
                    Rgba::WHITE.with_alpha(0.92 * alpha),
                );
            }
        }
    }

    list.pop_scissor();
}

// ---------------------------------------------------------------------------
// 3. Syntax-Highlighted Diagnostic Logs Console
// ---------------------------------------------------------------------------

#[allow(clippy::too_many_arguments)]
pub fn build_logs(
    ctrl: &mut UiController,
    state: &UiState,
    lo: &LogsState,
    palette: &ThemePalette,
    body_rect: Rect,
    dp: f32,
    atlas: &mut TextureAtlas,
    list: &mut DrawList,
) -> f32 {
    let liquid = state.skin == Skin::Liquid;
    let card_r = if liquid { 22.0 * dp } else { 12.0 * dp };
    let power = if liquid { 4.0 } else { 2.0 };
    let start_y = body_rect.y - ctrl.scroll_y;
    let mut y = start_y;

    // Toolbar panel (export / refresh / copy + level filters)
    let mut flow = FlowLayout::new(body_rect.x + 12.0 * dp, body_rect.right() - 12.0 * dp, y + 10.0 * dp, 34.0 * dp, 6.0 * dp, 6.0 * dp);
    let r_ref = flow.place(measure_pill_w(atlas, &lo.s_refresh, 12.0 * dp, true, dp));
    let r_cpy = flow.place(measure_pill_w(atlas, &lo.s_copy, 12.0 * dp, true, dp));
    let r_gm = flow.place(measure_pill_w(atlas, &lo.s_export_game, 12.0 * dp, true, dp));
    let r_cr = flow.place(measure_pill_w(atlas, &lo.s_share_crash, 12.0 * dp, true, dp));
    let r_ln = flow.place(measure_pill_w(atlas, &lo.s_export_launcher, 12.0 * dp, true, dp));
    let r_f0 = flow.place(measure_pill_w(atlas, &lo.s_filter_all, 11.5 * dp, false, dp));
    let r_f1 = flow.place(measure_pill_w(atlas, &lo.s_filter_err, 11.5 * dp, false, dp));
    let r_f2 = flow.place(measure_pill_w(atlas, &lo.s_filter_warn, 11.5 * dp, false, dp));
    let r_f3 = flow.place(measure_pill_w(atlas, &lo.s_filter_info, 11.5 * dp, false, dp));

    let tb_h = (flow.bottom() - y) + 10.0 * dp;
    let tb_r = Rect::new(body_rect.x, y, body_rect.w, tb_h);
    list.glass(glass_spec(state, palette, tb_r, card_r, power, 0.9, Rgba::TRANSPARENT, 0.0));

    let p = ctrl.push_hit(5400, r_ref, "logs.refresh", !lo.loading);
    draw_pill_button(state, palette, r_ref, &lo.s_refresh, Some(icon_id::RESET), PillStyle::Primary, !lo.loading, p, dp, atlas, list);
    let p = ctrl.push_hit(5401, r_cpy, "logs.copy", !lo.lines.is_empty());
    draw_pill_button(state, palette, r_cpy, &lo.s_copy, Some(icon_id::COPY), PillStyle::Normal, !lo.lines.is_empty(), p, dp, atlas, list);
    let p = ctrl.push_hit(5402, r_gm, "logs.shareGame", true);
    draw_pill_button(state, palette, r_gm, &lo.s_export_game, Some(icon_id::EXPORT), PillStyle::Normal, true, p, dp, atlas, list);
    let p = ctrl.push_hit(5403, r_cr, "logs.shareCrash", true);
    draw_pill_button(state, palette, r_cr, &lo.s_share_crash, Some(icon_id::EXPORT), PillStyle::Normal, true, p, dp, atlas, list);
    let p = ctrl.push_hit(5404, r_ln, "logs.shareLauncher", true);
    draw_pill_button(state, palette, r_ln, &lo.s_export_launcher, Some(icon_id::EXPORT), PillStyle::Normal, true, p, dp, atlas, list);

    for (idx, (rr, lbl, act)) in [
        (r_f0, &lo.s_filter_all, "logs.filter:0"),
        (r_f1, &lo.s_filter_err, "logs.filter:1"),
        (r_f2, &lo.s_filter_warn, "logs.filter:2"),
        (r_f3, &lo.s_filter_info, "logs.filter:3"),
    ]
    .into_iter()
    .enumerate()
    {
        let p = ctrl.push_hit(5410 + idx as u32, rr, act, true);
        draw_pill_button(state, palette, rr, lbl, None, if lo.filter as usize == idx { PillStyle::Selected } else { PillStyle::Normal }, true, p, dp, atlas, list);
    }
    y += tb_h + 10.0 * dp;

    // Dark syntax-highlighted console surface (scissor-culled line by line!)
    let pad = 12.0 * dp;
    let line_h = 18.0 * dp;
    let content_lines = lo.lines.len().max(1);
    let box_h = (content_lines as f32 * line_h + pad * 2.0).max(200.0 * dp);
    let con_r = Rect::new(body_rect.x, y, body_rect.w, box_h);
    list.rect_bordered(
        con_r,
        if liquid { 18.0 * dp } else { 10.0 * dp },
        2.0,
        Rgba::from_rgb_hex(0x211f24, 0.96),
        palette.outline.with_alpha(0.55),
        1.0 * dp,
    );

    if lo.lines.is_empty() {
        list.text(atlas, &lo.s_empty, con_r.x + pad, con_r.y + pad, 12.0 * dp, false, con_r.w - pad * 2.0, 2, 0, Rgba::from_rgb_hex(0xaaa5aa, 1.0));
    } else {
        let max_w = (con_r.w - pad * 2.0).max(100.0 * dp);
        for (i, ln) in lo.lines.iter().enumerate() {
            let ly = con_r.y + pad + (i as f32) * line_h;
            if !is_visible_y(ly, line_h, body_rect, dp) {
                continue;
            }
            let col = match ln.level {
                1 => Rgba::from_rgb_hex(0x68baff, 1.0), // Info
                2 => Rgba::from_rgb_hex(0xffcc59, 1.0), // Warn
                3 => Rgba::from_rgb_hex(0xff8787, 1.0), // Error / Fatal
                4 => Rgba::from_rgb_hex(0xb3a6dc, 1.0), // Debug
                _ => Rgba::from_rgb_hex(0xd5d1d4, 1.0), // Normal
            };
            list.text(atlas, &ln.text, con_r.x + pad, ly, 11.0 * dp, false, max_w, 1, 0, col);
        }
    }

    (con_r.bottom() - start_y) + 14.0 * dp
}

// ---------------------------------------------------------------------------
// 4. Session Activity Log
// ---------------------------------------------------------------------------

#[allow(clippy::too_many_arguments)]
pub fn build_activity(
    ctrl: &mut UiController,
    state: &UiState,
    ac: &ActivityState,
    palette: &ThemePalette,
    body_rect: Rect,
    dp: f32,
    atlas: &mut TextureAtlas,
    list: &mut DrawList,
) -> f32 {
    let liquid = state.skin == Skin::Liquid;
    let card_r = if liquid { 22.0 * dp } else { 12.0 * dp };
    let power = if liquid { 4.0 } else { 2.0 };
    let start_y = body_rect.y - ctrl.scroll_y;
    let mut y = start_y;

    let mut flow = FlowLayout::new(body_rect.x + 12.0 * dp, body_rect.right() - 12.0 * dp, y + 10.0 * dp, 34.0 * dp, 6.0 * dp, 6.0 * dp);
    let r_f0 = flow.place(measure_pill_w(atlas, &ac.s_filter_all, 12.0 * dp, false, dp));
    let r_f1 = flow.place(measure_pill_w(atlas, &ac.s_filter_cfg, 12.0 * dp, false, dp));
    let r_f2 = flow.place(measure_pill_w(atlas, &ac.s_filter_task, 12.0 * dp, false, dp));
    let r_f3 = flow.place(measure_pill_w(atlas, &ac.s_filter_tip, 12.0 * dp, false, dp));
    let r_clr = flow.place(measure_pill_w(atlas, &ac.s_clear, 12.0 * dp, true, dp));
    let badge_w = measure_text_w(atlas, &ac.s_session_badge, 11.0 * dp, true, 140.0 * dp).0 + 18.0 * dp;
    let r_bdg = flow.place(badge_w);

    let tb_h = (flow.bottom() - y) + 10.0 * dp;
    let tb_r = Rect::new(body_rect.x, y, body_rect.w, tb_h);
    list.glass(glass_spec(state, palette, tb_r, card_r, power, 0.9, Rgba::TRANSPARENT, 0.0));

    for (idx, (rr, lbl, act)) in [
        (r_f0, &ac.s_filter_all, "activity.filter:0"),
        (r_f1, &ac.s_filter_cfg, "activity.filter:1"),
        (r_f2, &ac.s_filter_task, "activity.filter:2"),
        (r_f3, &ac.s_filter_tip, "activity.filter:3"),
    ]
    .into_iter()
    .enumerate()
    {
        let p = ctrl.push_hit(5500 + idx as u32, rr, act, true);
        draw_pill_button(state, palette, rr, lbl, None, if ac.filter as usize == idx { PillStyle::Selected } else { PillStyle::Normal }, true, p, dp, atlas, list);
    }
    let clr_act = format!("confirm:activity.clear\x1f{}\x1f{}\x1f{}\x1f1", ac.s_clear_title, ac.s_clear_msg, ac.s_clear_confirm);
    let p = ctrl.push_hit(5510, r_clr, clr_act, !ac.items.is_empty());
    draw_pill_button(state, palette, r_clr, &ac.s_clear, Some(icon_id::TRASH), PillStyle::Destructive, !ac.items.is_empty(), p, dp, atlas, list);
    draw_badge(Rect::new(r_bdg.x, r_bdg.y + 5.0 * dp, r_bdg.w, 24.0 * dp), &ac.s_session_badge, palette.selected, palette.primary, 11.0 * dp, true, atlas, list);
    y += tb_h + 10.0 * dp;

    if ac.items.is_empty() {
        let er = Rect::new(body_rect.x, y, body_rect.w, 180.0 * dp);
        draw_empty_state(state, palette, er, icon_id::RESET, &ac.s_empty_title, &ac.s_empty_desc, dp, atlas, list);
        return (er.bottom() - start_y) + 14.0 * dp;
    }

    for item in &ac.items {
        let ch = 64.0 * dp;
        let cr = Rect::new(body_rect.x, y, body_rect.w, ch);
        if is_visible_y(y, ch, body_rect, dp) {
            list.glass(glass_spec(state, palette, cr, card_r, power, 0.85, Rgba::TRANSPARENT, 0.0));
            let ico_bg = Rect::new(cr.x + 12.0 * dp, cr.y + (ch - 36.0 * dp) * 0.5, 36.0 * dp, 36.0 * dp);
            list.rect_rounded(ico_bg, 12.0 * dp, 2.0, palette.selected);
            list.icon(center_square(ico_bg, 18.0 * dp), item.icon, palette.primary);
            let tx = ico_bg.right() + 12.0 * dp;
            let tw = (cr.right() - tx - 14.0 * dp).max(80.0 * dp);
            list.text(atlas, &item.text, tx, cr.y + 12.0 * dp, 13.0 * dp, true, tw, 1, 0, palette.on_surface);
            list.text(atlas, &item.meta, tx, cr.y + 36.0 * dp, 11.5 * dp, false, tw, 1, 0, palette.on_surface_variant);
        }
        y += ch + 8.0 * dp;
    }

    (y - start_y) + 14.0 * dp
}

// ---------------------------------------------------------------------------
// 5. News & Release Announcements
// ---------------------------------------------------------------------------

#[allow(clippy::too_many_arguments)]
pub fn build_news(
    ctrl: &mut UiController,
    state: &UiState,
    nw: &NewsState,
    palette: &ThemePalette,
    body_rect: Rect,
    dp: f32,
    atlas: &mut TextureAtlas,
    list: &mut DrawList,
) -> f32 {
    let liquid = state.skin == Skin::Liquid;
    let card_r = if liquid { 22.0 * dp } else { 12.0 * dp };
    let power = if liquid { 4.0 } else { 2.0 };
    let start_y = body_rect.y - ctrl.scroll_y;
    let mut y = start_y;

    let rw = measure_pill_w(atlas, &nw.s_refresh, 12.0 * dp, true, dp);
    let rr = Rect::new(body_rect.x, y, rw, 36.0 * dp);
    let p = ctrl.push_hit(5600, rr, "news.refresh", !nw.loading);
    draw_pill_button(state, palette, rr, &nw.s_refresh, Some(icon_id::RESET), PillStyle::Primary, !nw.loading, p, dp, atlas, list);
    if !nw.error_banner.is_empty() {
        list.text(
            atlas,
            &nw.error_banner,
            rr.right() + 12.0 * dp,
            y + 9.0 * dp,
            12.0 * dp,
            false,
            (body_rect.right() - rr.right() - 16.0 * dp).max(80.0 * dp),
            2,
            0,
            palette.on_surface_variant,
        );
    }
    y += 46.0 * dp;

    if nw.items.is_empty() {
        let er = Rect::new(body_rect.x, y, body_rect.w, 170.0 * dp);
        draw_empty_state(state, palette, er, icon_id::INFO, &nw.s_empty, "", dp, atlas, list);
        return (er.bottom() - start_y) + 14.0 * dp;
    }

    let pad = 16.0 * dp;
    let inner_w = (body_rect.w - pad * 2.0).max(100.0 * dp);
    let mut hit_id = 5610u32;

    for item in &nw.items {
        let est_th = measure_text_cached_or_est(atlas, &item.title, 15.0 * dp, true, inner_w, 2).1;
        let est_mh = measure_text_cached_or_est(atlas, &item.meta, 11.5 * dp, false, inner_w, 1).1;
        let est_bh = if item.body.is_empty() {
            0.0
        } else {
            measure_text_cached_or_est(atlas, &item.body, 12.5 * dp, false, inner_w, 18).1 + 10.0 * dp
        };
        let lh = if item.links.is_empty() { 0.0 } else { 42.0 * dp };
        let est_ch = pad * 2.0 + est_th + 4.0 * dp + est_mh + est_bh + lh;
        if is_visible_y(y, est_ch, body_rect, dp) {
            let (_, th) = measure_text_multiline(atlas, &item.title, 15.0 * dp, true, inner_w, 2);
            let (_, mh) = measure_text_w(atlas, &item.meta, 11.5 * dp, false, inner_w);
            let bh = if item.body.is_empty() {
                0.0
            } else {
                measure_text_multiline(atlas, &item.body, 12.5 * dp, false, inner_w, 18).1 + 10.0 * dp
            };
            let ch = pad * 2.0 + th + 4.0 * dp + mh + bh + lh;
            let cr = Rect::new(body_rect.x, y, body_rect.w, ch);
            list.glass(glass_spec(state, palette, cr, card_r, power, 0.9, Rgba::TRANSPARENT, 0.0));
            let mut cy = cr.y + pad;
            let (_, th) = list.text(atlas, &item.title, cr.x + pad, cy, 15.0 * dp, true, inner_w, 2, 0, palette.on_surface);
            cy += th + 4.0 * dp;
            let (_, mh) = list.text(atlas, &item.meta, cr.x + pad, cy, 11.5 * dp, false, inner_w, 1, 0, palette.primary);
            cy += mh + 8.0 * dp;
            if !item.body.is_empty() {
                let (_, b_h) = list.text(atlas, &item.body, cr.x + pad, cy, 12.5 * dp, false, inner_w, 18, 0, palette.on_surface_variant);
                cy += b_h + 10.0 * dp;
            }
            if !item.links.is_empty() {
                let mut flow = FlowLayout::new(cr.x + pad, cr.right() - pad, cy, 32.0 * dp, 8.0 * dp, 6.0 * dp);
                for (lbl, url) in &item.links {
                    let lr = flow.place(measure_pill_w(atlas, lbl, 12.0 * dp, false, dp));
                    let hid = next_id(&mut hit_id);
                    let p = ctrl.push_hit(hid, lr, format!("openUrl:{url}"), true);
                    draw_pill_button(state, palette, lr, lbl, None, PillStyle::Selected, true, p, dp, atlas, list);
                }
            }
            y += ch + 10.0 * dp;
        } else {
            hit_id = hit_id.wrapping_add(item.links.len() as u32);
            y += est_ch + 10.0 * dp;
        }
    }

    (y - start_y) + 14.0 * dp
}
