package io.github.foundationgames.automobility.item;

import io.github.foundationgames.automobility.Automobility;
import io.github.foundationgames.automobility.automobile.AutomobileComponent;
import io.github.foundationgames.automobility.util.SimpleMapContentRegistry;
import net.minecraft.ChatFormatting;
import net.minecraft.core.Holder;
import net.minecraft.core.HolderLookup;
import net.minecraft.core.Registry;
import net.minecraft.nbt.Tag;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.CreativeModeTab;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.TooltipFlag;
import net.minecraft.world.level.Level;
import org.jetbrains.annotations.Nullable;

import java.util.List;

public abstract class AutomobileComponentItem<T extends AutomobileComponent<T>, V> extends Item implements CustomCreativeOutput {
    protected final String nbtKey;
    protected final String translationKey;

    public AutomobileComponentItem(Properties settings, String nbtKey, String translationKey) {
        super(settings);
        this.nbtKey = nbtKey;
        this.translationKey = translationKey;
    }

    public ItemStack createStack(V componentDescription) {
        var stack = new ItemStack(this);
        this.setComponent(stack, componentDescription);
        return stack;
    }

    public abstract void setComponent(ItemStack stack, V desc);

    public abstract T getComponent(ItemStack stack, @Nullable HolderLookup.Provider registries);

    public abstract ResourceLocation getComponentId(ItemStack stack, T component);

    public void setComponentId(ItemStack stack, ResourceLocation id) {
        stack.getOrCreateTag().putString(this.nbtKey, id.toString());
    }

    protected @Nullable ResourceLocation readComponentId(ItemStack stack) {
        if (stack.hasTag() && stack.getTag().contains(this.nbtKey, Tag.TAG_STRING)) {
            return ResourceLocation.tryParse(stack.getTag().getString(this.nbtKey));
        }

        return null;
    }

    @Override
    public void appendHoverText(ItemStack stack, @Nullable Level world, List<Component> tooltip, TooltipFlag tooltipFlag) {
        super.appendHoverText(stack, world, tooltip, tooltipFlag);
        var component = this.getComponent(stack, world != null ? world.registryAccess() : null);
        var id = this.getComponentId(stack, component);
        var compKey = id.getNamespace()+"."+id.getPath();
        tooltip.add(Component.translatable(this.translationKey+"."+compKey).withStyle(ChatFormatting.BLUE));

        component.appendTexts(tooltip::add, component);
    }

    public boolean isVisible(T component) {
        return !component.isEmpty();
    }

    protected boolean addToCreative(T component) {
        return !component.isEmpty();
    }

    public static class Dynamic<T extends AutomobileComponent<T>> extends AutomobileComponentItem<T, ResourceKey<T>> {
        public final ResourceKey<Registry<T>> registryKey;
        public final T defaultComponent;

        public Dynamic(Properties settings, String nbtKey, String translationKey, ResourceKey<Registry<T>> registryKey, T defaultComponent) {
            super(settings, nbtKey, translationKey);
            this.registryKey = registryKey;
            this.defaultComponent = defaultComponent;
        }

        @Override
        public void setComponent(ItemStack stack, ResourceKey<T> component) {
            this.setComponentId(stack, component.location());
        }

        public @Nullable ResourceKey<T> getComponentKey(ItemStack stack) {
            var id = this.readComponentId(stack);
            if (id == null) {
                return null;
            }

            return ResourceKey.create(this.registryKey, id);
        }

        @Override
        public T getComponent(ItemStack stack, @Nullable HolderLookup.Provider registries) {
            var key = this.getComponentKey(stack);
            if (key == null || registries == null) {
                return defaultComponent;
            }

            return registries.lookupOrThrow(registryKey).get(key).map(Holder.Reference::value).orElse(defaultComponent);
        }

        @Override
        public ResourceLocation getComponentId(ItemStack stack, T component) {
            var id = this.readComponentId(stack);
            if (id == null) return Automobility.rl("empty");

            return id;
        }

        public Holder<T> lookupComponent(ItemStack stack, HolderLookup.Provider registries) {
            var key = this.getComponentKey(stack);
            if (key == null) {
                return Holder.direct(defaultComponent);
            }

            return registries.lookupOrThrow(registryKey).get(key).map(r -> (Holder<T>)r).orElse(Holder.direct(defaultComponent));
        }

        @Override
        public void provideCreativeOutput(CreativeModeTab.Output output, HolderLookup.Provider registries) {
            registries.lookupOrThrow(registryKey).listElements().forEach(ref ->
                    ref.unwrapKey().ifPresent(key -> {
                        var component = ref.value();
                        if (addToCreative(component)) output.accept(this.createStack(key));
                    }));
        }
    }

    public static class Builtin<T extends AutomobileComponent<T>> extends AutomobileComponentItem<T, T> {
        protected final SimpleMapContentRegistry<T> registry;

        public Builtin(Properties settings, String nbtKey, String translationKey, SimpleMapContentRegistry<T> registry) {
            super(settings, nbtKey, translationKey);

            this.registry = registry;
        }

        @Override
        public void setComponent(ItemStack stack, T component) {
            this.setComponentId(stack, component.getId());
        }

        @Override
        public T getComponent(ItemStack stack, @Nullable HolderLookup.Provider registries) {
            return this.registry.getOrDefault(this.readComponentId(stack));
        }

        @Override
        public ResourceLocation getComponentId(ItemStack stack, T component) {
            return component.getId();
        }

        @Override
        public void provideCreativeOutput(CreativeModeTab.Output output, HolderLookup.Provider registries) {
            this.registry.forEach(component -> {
                if (addToCreative(component)) output.accept(this.createStack(component));
            });
        }
    }
}
