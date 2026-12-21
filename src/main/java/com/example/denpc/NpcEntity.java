package com.example.denpc;

import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.network.syncher.EntityDataAccessor;
import net.minecraft.network.syncher.EntityDataSerializers;
import net.minecraft.network.syncher.SynchedEntityData;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.PathfinderMob;
import net.minecraft.world.entity.ai.attributes.AttributeSupplier;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.ai.goal.FloatGoal;
import net.minecraft.world.entity.ai.goal.LookAtPlayerGoal;
import net.minecraft.world.entity.ai.goal.RandomLookAroundGoal;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraftforge.network.PacketDistributor;
import net.minecraftforge.registries.ForgeRegistries;

public class NpcEntity extends PathfinderMob {
    private static final EntityDataAccessor<String> DATA_JSON =
            SynchedEntityData.defineId(NpcEntity.class, EntityDataSerializers.STRING);

    private NpcData cachedData;
    private String lastJson = "";

    public NpcEntity(EntityType<? extends PathfinderMob> type, Level level) {
        super(type, level);
        this.setPersistenceRequired();
        if (!level.isClientSide) {
            applyData(NpcData.createDefault());
        }
    }

    public static AttributeSupplier.Builder createAttributes() {
        return Mob.createMobAttributes()
                .add(Attributes.MAX_HEALTH, 20.0)
                .add(Attributes.MOVEMENT_SPEED, 0.25);
    }

    @Override
    protected void defineSynchedData() {
        super.defineSynchedData();
        this.entityData.define(DATA_JSON, NpcData.createDefault().toJson());
    }

    @Override
    protected void registerGoals() {
        this.goalSelector.addGoal(0, new FloatGoal(this));
        this.goalSelector.addGoal(1, new LookAtPlayerGoal(this, Player.class, 8.0f));
        this.goalSelector.addGoal(2, new RandomLookAroundGoal(this));
    }

    public NpcData getNpcData() {
        String raw = this.entityData.get(DATA_JSON);
        if (cachedData == null || !raw.equals(lastJson)) {
            lastJson = raw;
            cachedData = NpcData.fromJson(raw);
        }
        return cachedData;
    }

    public void applyData(NpcData data) {
        if (data == null) return;
        String json = data.toJson();
        this.entityData.set(DATA_JSON, json);
        this.lastJson = json;
        this.cachedData = data;
        this.setCustomName(Component.literal(data.name));
        this.setCustomNameVisible(data.showNameplate);
        this.setInvulnerable(data.invulnerable);

        if (data.heldItemId != null && !data.heldItemId.isBlank()) {
            try {
                Item item = ForgeRegistries.ITEMS.getValue(new ResourceLocation(data.heldItemId));
                this.setItemSlot(EquipmentSlot.MAINHAND, item != null ? new ItemStack(item) : ItemStack.EMPTY);
            } catch (Exception ignored) {
                this.setItemSlot(EquipmentSlot.MAINHAND, ItemStack.EMPTY);
            }
        } else {
            this.setItemSlot(EquipmentSlot.MAINHAND, ItemStack.EMPTY);
        }
        this.refreshDimensions();
    }

    public boolean isSlim() {
        return getNpcData().slim;
    }

    public float getNpcScale() {
        return Math.max(0.4f, Math.min(2.2f, getNpcData().scale));
    }

    public GaitType getGaitType() {
        return getNpcData().getGaitType();
    }

    @Override
    protected InteractionResult mobInteract(Player player, InteractionHand hand) {
        if (hand != InteractionHand.MAIN_HAND) return InteractionResult.PASS;
        if (!this.level().isClientSide && player instanceof ServerPlayer sp) {
            ModNetwork.CHANNEL.send(
                    PacketDistributor.PLAYER.with(() -> sp),
                    new ModNetwork.S2COpenInteractPacket(this.getId(), this.entityData.get(DATA_JSON))
            );
        }
        return InteractionResult.sidedSuccess(this.level().isClientSide);
    }

    @Override
    public boolean hurt(DamageSource source, float amount) {
        if (getNpcData().invulnerable && !source.isCreativePlayer()) return false;
        return super.hurt(source, amount);
    }

    @Override
    public boolean removeWhenFarAway(double distance) {
        return false;
    }

    @Override
    public void addAdditionalSaveData(CompoundTag tag) {
        super.addAdditionalSaveData(tag);
        tag.putString("NpcDataJson", this.entityData.get(DATA_JSON));
    }

    @Override
    public void readAdditionalSaveData(CompoundTag tag) {
        super.readAdditionalSaveData(tag);
        if (tag.contains("NpcDataJson")) {
            applyData(NpcData.fromJson(tag.getString("NpcDataJson")));
        }
    }
}
