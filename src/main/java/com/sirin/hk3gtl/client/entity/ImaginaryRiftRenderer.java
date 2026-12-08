package com.sirin.hk3gtl.client.entity;

import com.sirin.hk3gtl.common.entity.ImaginaryRiftEntity;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.entity.EntityRenderer;
import net.minecraft.client.renderer.entity.EntityRendererProvider;
import net.minecraft.resources.ResourceLocation;
import org.joml.Matrix4f;

public class ImaginaryRiftRenderer extends EntityRenderer<ImaginaryRiftEntity> {

    private static final ResourceLocation DUMMY =
            new ResourceLocation("minecraft", "textures/misc/white.png");

    public ImaginaryRiftRenderer(EntityRendererProvider.Context context) {
        super(context);
    }

    @Override
    public void render(ImaginaryRiftEntity entity, float entityYaw, float partialTicks,
                       PoseStack poseStack, MultiBufferSource buffer, int packedLight) {
        poseStack.pushPose();
        poseStack.translate(0, 1, 0);
        poseStack.mulPose(entityRenderDispatcher.cameraOrientation());
        var vertices = buffer.getBuffer(RenderType.lightning());
        var pose = poseStack.last().pose();
        diamond(vertices, pose, 0.28F, 0.88F, 145, 60, 235, 175);
        diamond(vertices, pose, 0.075F, 0.66F, 235, 200, 255, 230);
        poseStack.popPose();
        super.render(entity, entityYaw, partialTicks, poseStack, buffer, packedLight);
    }

    private static void diamond(VertexConsumer vertices, Matrix4f pose, float width, float height,
                                int red, int green, int blue, int alpha) {
        vertices.vertex(pose, 0, -height, 0).color(red, green, blue, alpha).endVertex();
        vertices.vertex(pose, width, 0, 0).color(red, green, blue, alpha).endVertex();
        vertices.vertex(pose, 0, height, 0).color(red, green, blue, alpha).endVertex();
        vertices.vertex(pose, -width, 0, 0).color(red, green, blue, alpha).endVertex();
    }

    @Override
    protected boolean shouldShowName(ImaginaryRiftEntity entity) {
        return true;
    }

    @Override
    public ResourceLocation getTextureLocation(ImaginaryRiftEntity entity) {
        return DUMMY;
    }
}
