package top.fifthlight.blazerod.render.common.runtime.load

import com.mojang.blaze3d.vertex.DefaultVertexFormat
import com.mojang.renderpearl.api.GpuFormat
import com.mojang.renderpearl.api.GpuFormat.ComponentType as GpuComponentType
import com.mojang.renderpearl.api.vertex.VertexFormatElement
import top.fifthlight.blazerod.model.Accessor
import top.fifthlight.blazerod.model.elementLength
import top.fifthlight.blazerod.model.read
import top.fifthlight.blazerod.model.readNormalized
import top.fifthlight.blazerod.model.util.*
import java.nio.ByteBuffer

object VertexLoadUtil {
    fun copyRawData(
        vertices: Int,
        stride: Int,
        srcAttribute: Accessor,
        dstBuffer: ByteBuffer,
        dstOffset: Int,
        dstLength: Int,
    ) {
        require(srcAttribute.elementLength == dstLength) { "Raw copy failed: Source element length (${srcAttribute.elementLength}) does not match destination element length ($dstLength)" }
        val srcByteBufferView = srcAttribute.bufferView ?: return
        val srcByteBuffer = srcByteBufferView.buffer.buffer.duplicate()
        var currentSrcOffset = srcAttribute.byteOffset + srcByteBufferView.byteOffset
        var currentDstOffset = dstOffset
        val srcStride = srcByteBufferView.byteStride.takeIf { it != 0 } ?: srcAttribute.elementLength

        repeat(vertices) {
            srcByteBuffer.position(currentSrcOffset)
            srcByteBuffer.limit(currentSrcOffset + dstLength)
            dstBuffer.position(currentDstOffset)
            dstBuffer.put(srcByteBuffer)
            srcByteBuffer.clear()
            dstBuffer.clear()
            currentSrcOffset += srcStride
            currentDstOffset += stride
        }
    }

    fun copyUnnormalizedData(
        stride: Int,
        srcAttribute: Accessor,
        dstBuffer: ByteBuffer,
        dstOffset: Int,
        targetElement: VertexFormatElement,
    ) {
        // 26.3: an element is (name, offset, GpuFormat). The component type and count come from the GpuFormat.
        val targetFormat = targetElement.format()
        require(srcAttribute.type.components == targetFormat.componentCount()) { "Copy unnormalized data failed: Source element count (${srcAttribute.type.components}) does not match destination element count (${targetFormat.componentCount()})" }
        if (srcAttribute.bufferView == null) {
            return
        }
        var currentDstOffset = dstOffset
        srcAttribute.read { elementBuffer ->
            repeat(srcAttribute.type.components) { component ->
                val dstComponentLength = targetFormat.componentType().byteSize()
                val absoluteDstOffset = currentDstOffset + component * dstComponentLength
                when (srcAttribute.componentType) {
                    Accessor.ComponentType.BYTE -> {
                        val value = elementBuffer.get()
                        when (targetFormat.componentType()) {
                            GpuComponentType.UINT_8, GpuComponentType.SINT_8 -> dstBuffer.put(
                                absoluteDstOffset,
                                value
                            )

                            GpuComponentType.UINT_16, GpuComponentType.SINT_16 -> dstBuffer.putShort(
                                absoluteDstOffset,
                                value.toShort()
                            )

                            GpuComponentType.UINT_32, GpuComponentType.SINT_32 -> dstBuffer.putInt(
                                absoluteDstOffset,
                                value.toInt()
                            )

                            GpuComponentType.FLOAT_32 -> dstBuffer.putFloat(
                                absoluteDstOffset,
                                elementBuffer.getFloat()
                            )

                            else -> unsupportedTarget(targetFormat)
                        }
                    }

                    Accessor.ComponentType.UNSIGNED_BYTE -> {
                        val value = elementBuffer.get().toUByte()
                        when (targetFormat.componentType()) {
                            GpuComponentType.UINT_8, GpuComponentType.SINT_8 -> dstBuffer.put(
                                absoluteDstOffset,
                                value.toByte()
                            )

                            GpuComponentType.UINT_16, GpuComponentType.SINT_16 -> dstBuffer.putShort(
                                absoluteDstOffset,
                                value.toShort()
                            )

                            GpuComponentType.UINT_32, GpuComponentType.SINT_32 -> dstBuffer.putInt(
                                absoluteDstOffset,
                                value.toInt()
                            )

                            GpuComponentType.FLOAT_32 -> dstBuffer.putFloat(absoluteDstOffset, value.toFloat())

                            else -> unsupportedTarget(targetFormat)
                        }
                    }

                    Accessor.ComponentType.SHORT -> {
                        val value = elementBuffer.getShort()
                        when (targetFormat.componentType()) {
                            GpuComponentType.UINT_8, GpuComponentType.SINT_8 -> {
                                require(value in Byte.MIN_VALUE..Byte.MAX_VALUE) { "Short input cannot be copied to byte output" }
                                dstBuffer.put(absoluteDstOffset, value.toByte())
                            }

                            GpuComponentType.UINT_16, GpuComponentType.SINT_16 -> dstBuffer.putShort(
                                absoluteDstOffset,
                                value
                            )

                            GpuComponentType.UINT_32, GpuComponentType.SINT_32 -> dstBuffer.putInt(
                                absoluteDstOffset,
                                value.toInt()
                            )

                            GpuComponentType.FLOAT_32 -> dstBuffer.putFloat(absoluteDstOffset, value.toFloat())

                            else -> unsupportedTarget(targetFormat)
                        }
                    }

                    Accessor.ComponentType.UNSIGNED_SHORT -> {
                        val value = elementBuffer.getShort().toUShort()
                        when (targetFormat.componentType()) {
                            GpuComponentType.UINT_8, GpuComponentType.SINT_8 -> {
                                require(value in UByte.MIN_VALUE..UByte.MAX_VALUE) { "Short input cannot be copied to byte output" }
                                dstBuffer.put(absoluteDstOffset, value.toByte())
                            }

                            GpuComponentType.UINT_16, GpuComponentType.SINT_16 -> dstBuffer.putShort(
                                absoluteDstOffset,
                                value.toShort()
                            )

                            GpuComponentType.UINT_32, GpuComponentType.SINT_32 -> dstBuffer.putInt(
                                absoluteDstOffset,
                                value.toInt()
                            )

                            GpuComponentType.FLOAT_32 -> dstBuffer.putFloat(absoluteDstOffset, value.toFloat())

                            else -> unsupportedTarget(targetFormat)
                        }
                    }

                    Accessor.ComponentType.UNSIGNED_INT -> {
                        val value = elementBuffer.getInt().toUInt()
                        when (targetFormat.componentType()) {
                            GpuComponentType.UINT_8, GpuComponentType.SINT_8 -> {
                                require(value in UByte.MIN_VALUE..UByte.MAX_VALUE) { "Int input cannot be copied to byte output" }
                                dstBuffer.put(absoluteDstOffset, value.toByte())
                            }

                            GpuComponentType.UINT_16, GpuComponentType.SINT_16 -> {
                                require(value in UShort.MIN_VALUE..UShort.MAX_VALUE) { "Int input cannot be copied to Short output" }
                                dstBuffer.putShort(absoluteDstOffset, value.toShort())
                            }

                            GpuComponentType.UINT_32, GpuComponentType.SINT_32 -> dstBuffer.putInt(
                                absoluteDstOffset,
                                value.toInt()
                            )

                            GpuComponentType.FLOAT_32 -> dstBuffer.putFloat(absoluteDstOffset, value.toFloat())

                            else -> unsupportedTarget(targetFormat)
                        }
                    }

                    Accessor.ComponentType.FLOAT -> {
                        require(targetFormat.componentType() == GpuComponentType.FLOAT_32) { "Float input can only be copied to float output" }
                        dstBuffer.putFloat(absoluteDstOffset, elementBuffer.getFloat())
                    }
                }
            }
            currentDstOffset += stride
        }
    }

    fun copyNormalizedData(
        stride: Int,
        srcAttribute: Accessor,
        dstBuffer: ByteBuffer,
        dstOffset: Int,
        targetComponentType: GpuComponentType,
        componentsToWrite: Int,
        fillAlphaValue: Float? = null,
    ) {
        if (fillAlphaValue != null) {
            require(srcAttribute.type == Accessor.AccessorType.VEC3 && componentsToWrite == 4) {
                "Fill alpha value is only supported for vec3 input attributes with 4 output components"
            }
        }
        if (srcAttribute.bufferView == null) {
            return
        }

        var currentDstOffset = dstOffset
        var dstComponentIndex = 0
        val byteSizePerComponent = targetComponentType.byteSize()

        srcAttribute.readNormalized { value ->
            val absoluteDstOffset = currentDstOffset + dstComponentIndex * byteSizePerComponent
            when (targetComponentType) {
                GpuComponentType.FLOAT_32 -> dstBuffer.putFloat(
                    absoluteDstOffset,
                    value
                )

                GpuComponentType.UNORM_8 -> dstBuffer.put(
                    absoluteDstOffset,
                    value.toNormalizedUByte()
                )

                GpuComponentType.SNORM_8 -> dstBuffer.put(
                    absoluteDstOffset,
                    value.toNormalizedSByte()
                )

                GpuComponentType.UNORM_16 -> dstBuffer.putShort(
                    absoluteDstOffset,
                    value.toNormalizedUShort()
                )

                GpuComponentType.SNORM_16 -> dstBuffer.putShort(
                    absoluteDstOffset,
                    value.toNormalizedSShort()
                )

                // 26.3 has no 32-bit normalized formats
                else -> throw IllegalArgumentException("Unsupported normalized target component type: $targetComponentType")
            }
            dstComponentIndex++

            if (dstComponentIndex == 3 && fillAlphaValue != null) {
                val absoluteDstOffsetAlpha = currentDstOffset + 3 * byteSizePerComponent
                when (targetComponentType) {
                    GpuComponentType.FLOAT_32 -> dstBuffer.putFloat(
                        absoluteDstOffsetAlpha,
                        fillAlphaValue
                    )

                    GpuComponentType.UNORM_8 -> dstBuffer.put(
                        absoluteDstOffsetAlpha,
                        fillAlphaValue.toNormalizedUByte()
                    )

                    GpuComponentType.SNORM_8 -> dstBuffer.put(
                        absoluteDstOffsetAlpha,
                        fillAlphaValue.toNormalizedSByte()
                    )

                    GpuComponentType.UNORM_16 -> dstBuffer.putShort(
                        absoluteDstOffsetAlpha,
                        fillAlphaValue.toNormalizedUShort()
                    )

                    GpuComponentType.SNORM_16 -> dstBuffer.putShort(
                        absoluteDstOffsetAlpha,
                        fillAlphaValue.toNormalizedSShort()
                    )

                    // 26.3 has no 32-bit normalized formats
                    else -> throw IllegalArgumentException("Unsupported normalized target component type: $targetComponentType")
                }
                dstComponentIndex++
            }

            if (dstComponentIndex == componentsToWrite) {
                dstComponentIndex = 0
                currentDstOffset += stride
            }
        }
    }

    fun copyAttributeData(
        vertices: Int,
        stride: Int,
        element: VertexFormatElement,
        normalized: Boolean,
        srcAttribute: Accessor,
        dstBuffer: ByteBuffer,
        dstOffset: Int,
    ) {
        val isFloat = srcAttribute.componentType == Accessor.ComponentType.FLOAT
        require(normalized == srcAttribute.normalized || isFloat) { "Source attribute's normalized ${srcAttribute.normalized} don't match target element $normalized" }
        require(srcAttribute.count == vertices) { "Source attribute's vertex count ${srcAttribute.count} don't match target vertex count $vertices" }
        val format = element.format()
        val dstLength = format.blockSize()
        if (srcAttribute.bufferView == null) {
            return
        }

        val canCopyRaw = srcAttribute.componentType == Accessor.ComponentType.FLOAT &&
                !srcAttribute.normalized &&
                srcAttribute.elementLength == dstLength &&
                format.componentType() == GpuComponentType.FLOAT_32

        if (canCopyRaw) {
            copyRawData(
                vertices = vertices,
                stride = stride,
                srcAttribute = srcAttribute,
                dstBuffer = dstBuffer,
                dstOffset = dstOffset,
                dstLength = dstLength,
            )
        } else if (normalized) {
            val fillAlpha =
                if (element.name() == DefaultVertexFormat.COLOR_SEMANTIC_NAME && srcAttribute.type.components == 3 && format.componentCount() == 4) {
                    1f
                } else {
                    null
                }

            copyNormalizedData(
                stride = stride,
                srcAttribute = srcAttribute,
                dstBuffer = dstBuffer,
                dstOffset = dstOffset,
                targetComponentType = format.componentType(),
                componentsToWrite = format.componentCount(),
                fillAlphaValue = fillAlpha,
            )
        } else {
            copyUnnormalizedData(
                stride = stride,
                srcAttribute = srcAttribute,
                dstBuffer = dstBuffer,
                dstOffset = dstOffset,
                targetElement = element,
            )
        }
    }

    private fun unsupportedTarget(format: GpuFormat): Nothing =
        throw IllegalArgumentException("Unsupported unnormalized target format: $format")
}
