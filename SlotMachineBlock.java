package com.ludomania;

import com.mojang.serialization.MapCodec;
import net.minecraft.block.Block;
import net.minecraft.block.BlockState;
import net.minecraft.block.HorizontalFacingBlock;
import net.minecraft.entity.effect.StatusEffectInstance;
import net.minecraft.entity.effect.StatusEffects;
import net.minecraft.entity.player.PlayerEntity;
import net.minecraft.entity.player.PlayerInventory;
import net.minecraft.item.ItemPlacementContext;
import net.minecraft.item.ItemStack;
import net.minecraft.sound.SoundCategory;
import net.minecraft.sound.SoundEvents;
import net.minecraft.state.StateManager;
import net.minecraft.text.MutableText;
import net.minecraft.text.Text;
import net.minecraft.util.ActionResult;
import net.minecraft.util.Formatting;
import net.minecraft.util.hit.BlockHitResult;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Direction;
import net.minecraft.world.World;
import org.jetbrains.annotations.Nullable;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

/**
 * Игровой автомат. ПКМ = 1 фишка за спин. Выплаты намеренно ниже ставок (~80% RTP):
 * «Казино всегда в плюсе». Чем дольше играешь — тем хуже самочувствие.
 * Только внутриигровая валюта, никаких реальных денег.
 */
public class SlotMachineBlock extends HorizontalFacingBlock {
    public static final MapCodec<SlotMachineBlock> CODEC = createCodec(SlotMachineBlock::new);

    private record Symbol(String glyph, Formatting color, int weight, int payout) {}

    // Вес / выплата за три одинаковых. Суммарный вес = 15.
    private static final Symbol[] SYMBOLS = {
            new Symbol("7", Formatting.RED, 1, 25),
            new Symbol("\u2605", Formatting.GOLD, 2, 10),
            new Symbol("\u2666", Formatting.AQUA, 3, 6),
            new Symbol("\u2665", Formatting.LIGHT_PURPLE, 4, 4),
            new Symbol("\u2663", Formatting.GREEN, 5, 3)
    };
    private static final int TOTAL_WEIGHT = 15;

    private static final long SESSION_TIMEOUT_TICKS = 20L * 60 * 5; // 5 минут без игры — сессия сбрасывается

    private static final class Session {
        int spins;
        int lost;
        int lossStreak;
        long lastTick;

        void reset() {
            spins = 0;
            lost = 0;
            lossStreak = 0;
        }
    }

    private static final Map<UUID, Session> SESSIONS = new HashMap<>();

    public SlotMachineBlock(Settings settings) {
        super(settings);
        setDefaultState(getStateManager().getDefaultState().with(FACING, Direction.NORTH));
    }

    @Override
    protected MapCodec<? extends HorizontalFacingBlock> getCodec() {
        return CODEC;
    }

    @Override
    protected void appendProperties(StateManager.Builder<Block, BlockState> builder) {
        builder.add(FACING);
    }

    @Nullable
    @Override
    public BlockState getPlacementState(ItemPlacementContext ctx) {
        return getDefaultState().with(FACING, ctx.getHorizontalPlayerFacing().getOpposite());
    }

    @Override
    protected ActionResult onUse(BlockState state, World world, BlockPos pos, PlayerEntity player, BlockHitResult hit) {
        if (world.isClient()) {
            return ActionResult.SUCCESS;
        }

        if (countChips(player) < 1) {
            player.sendMessage(Text.translatable("msg.ludomania.no_chips").formatted(Formatting.RED), true);
            world.playSound((PlayerEntity) null, pos, SoundEvents.ENTITY_VILLAGER_NO, SoundCategory.BLOCKS, 1.0f, 1.0f);
            return ActionResult.SUCCESS_SERVER;
        }

        Session session = SESSIONS.computeIfAbsent(player.getUuid(), k -> new Session());
        long now = world.getTime();
        if (now - session.lastTick > SESSION_TIMEOUT_TICKS) {
            session.reset();
        }
        session.lastTick = now;
        session.spins++;

        takeChip(player);

        Symbol a = pick(world);
        Symbol b = pick(world);
        Symbol c = pick(world);

        MutableText reel = Text.empty()
                .append(Text.literal("[ ").formatted(Formatting.GRAY))
                .append(Text.literal(a.glyph()).formatted(a.color(), Formatting.BOLD))
                .append(Text.literal(" | ").formatted(Formatting.GRAY))
                .append(Text.literal(b.glyph()).formatted(b.color(), Formatting.BOLD))
                .append(Text.literal(" | ").formatted(Formatting.GRAY))
                .append(Text.literal(c.glyph()).formatted(c.color(), Formatting.BOLD))
                .append(Text.literal(" ]").formatted(Formatting.GRAY));

        MutableText result;
        if (a == b && b == c) {
            int win = a.payout();
            player.getInventory().offerOrDrop(new ItemStack(Ludomania.CASINO_CHIP, win));
            session.lossStreak = 0;
            session.lost = Math.max(0, session.lost - (win - 1));
            result = Text.translatable("msg.ludomania.win", win).formatted(Formatting.GOLD, Formatting.BOLD);
            world.playSound((PlayerEntity) null, pos, SoundEvents.UI_TOAST_CHALLENGE_COMPLETE, SoundCategory.BLOCKS, 1.0f, 1.0f);
        } else if (a == b || b == c || a == c) {
            player.getInventory().offerOrDrop(new ItemStack(Ludomania.CASINO_CHIP, 1));
            session.lossStreak = 0;
            result = Text.translatable("msg.ludomania.push").formatted(Formatting.YELLOW);
            world.playSound((PlayerEntity) null, pos, SoundEvents.ENTITY_EXPERIENCE_ORB_PICKUP, SoundCategory.BLOCKS, 1.0f, 1.0f);
        } else {
            session.lost++;
            session.lossStreak++;
            result = Text.translatable("msg.ludomania.lose", session.lost).formatted(Formatting.RED);
            if (session.lossStreak >= 3) {
                result.append(Text.literal("  ")).append(Text.translatable("msg.ludomania.streak").formatted(Formatting.DARK_GRAY, Formatting.ITALIC));
            }
            world.playSound((PlayerEntity) null, pos, SoundEvents.BLOCK_NOTE_BLOCK_BASS.value(), SoundCategory.BLOCKS, 1.0f, 0.6f);
        }

        player.sendMessage(Text.empty().append(reel).append(Text.literal("  ")).append(result), true);

        applyAddiction(player, session);
        return ActionResult.SUCCESS_SERVER;
    }

    /** «Лудомания»: чем больше спинов подряд, тем хуже игроку. */
    private static void applyAddiction(PlayerEntity player, Session s) {
        if (s.spins == 6) {
            player.sendMessage(Text.translatable("msg.ludomania.warn1").formatted(Formatting.GRAY, Formatting.ITALIC), false);
        }
        if (s.spins == 12) {
            player.sendMessage(Text.translatable("msg.ludomania.warn2").formatted(Formatting.GRAY, Formatting.ITALIC), false);
        }
        if (s.spins == 20) {
            player.sendMessage(Text.translatable("msg.ludomania.warn3").formatted(Formatting.DARK_RED, Formatting.ITALIC), false);
        }
        if (s.spins >= 12) {
            player.addStatusEffect(new StatusEffectInstance(StatusEffects.SLOWNESS, 300, 1));
        }
        if (s.spins >= 20) {
            player.addStatusEffect(new StatusEffectInstance(StatusEffects.NAUSEA, 300, 0));
        }
    }

    private static Symbol pick(World world) {
        int roll = world.getRandom().nextInt(TOTAL_WEIGHT);
        for (Symbol s : SYMBOLS) {
            roll -= s.weight();
            if (roll < 0) {
                return s;
            }
        }
        return SYMBOLS[SYMBOLS.length - 1];
    }

    private static int countChips(PlayerEntity player) {
        int total = 0;
        PlayerInventory inv = player.getInventory();
        for (int i = 0; i < inv.size(); i++) {
            ItemStack stack = inv.getStack(i);
            if (stack.isOf(Ludomania.CASINO_CHIP)) {
                total += stack.getCount();
            }
        }
        return total;
    }

    private static void takeChip(PlayerEntity player) {
        PlayerInventory inv = player.getInventory();
        for (int i = 0; i < inv.size(); i++) {
            ItemStack stack = inv.getStack(i);
            if (stack.isOf(Ludomania.CASINO_CHIP)) {
                stack.decrement(1);
                return;
            }
        }
    }
}
