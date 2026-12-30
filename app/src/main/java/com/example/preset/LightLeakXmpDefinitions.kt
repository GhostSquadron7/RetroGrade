package com.example.preset

/**
 * Embedded Adobe Camera Raw / Lightroom `.xmp` definitions for RetroGrade's four built-in
 * analogue Light Leak presets, parsed directly through [XmpPresetParser] so every global
 * grading parameter and localized radial/linear mask originates from the genuine XMP source.
 */
internal object LightLeakXmpDefinitions {

    const val SOFT_AMBER_HAZE_XMP: String = """
<x:xmpmeta xmlns:x="adobe:ns:meta/">
 <rdf:RDF xmlns:rdf="http://www.w3.org/1999/02/22-rdf-syntax-ns#">
  <rdf:Description rdf:about=""
    xmlns:crs="http://ns.adobe.com/camera-raw-settings/1.0/"
   crs:WhiteBalance="Custom"
   crs:IncrementalTemperature="+5"
   crs:IncrementalTint="+2"
   crs:Exposure2012="+0.08"
   crs:Contrast2012="-16"
   crs:Highlights2012="-42"
   crs:Shadows2012="+26"
   crs:Whites2012="-16"
   crs:Blacks2012="+14"
   crs:Texture="-10"
   crs:Clarity2012="-12"
   crs:Dehaze="0"
   crs:Vibrance="-2"
   crs:Saturation="-2"
   crs:Sharpness="0"
   crs:HueAdjustmentRed="0"
   crs:HueAdjustmentOrange="0"
   crs:HueAdjustmentYellow="-4"
   crs:HueAdjustmentGreen="-6"
   crs:HueAdjustmentAqua="+2"
   crs:HueAdjustmentBlue="-6"
   crs:HueAdjustmentPurple="0"
   crs:HueAdjustmentMagenta="0"
   crs:SaturationAdjustmentRed="+8"
   crs:SaturationAdjustmentOrange="+4"
   crs:SaturationAdjustmentYellow="-10"
   crs:SaturationAdjustmentGreen="-14"
   crs:SaturationAdjustmentAqua="-4"
   crs:SaturationAdjustmentBlue="-6"
   crs:SaturationAdjustmentPurple="-6"
   crs:SaturationAdjustmentMagenta="-4"
   crs:LuminanceAdjustmentRed="+2"
   crs:LuminanceAdjustmentOrange="+4"
   crs:LuminanceAdjustmentYellow="+2"
   crs:LuminanceAdjustmentGreen="-2"
   crs:LuminanceAdjustmentAqua="-4"
   crs:LuminanceAdjustmentBlue="-4"
   crs:LuminanceAdjustmentPurple="0"
   crs:LuminanceAdjustmentMagenta="0"
   crs:SplitToningShadowHue="200"
   crs:SplitToningShadowSaturation="6"
   crs:SplitToningHighlightHue="45"
   crs:SplitToningHighlightSaturation="8"
   crs:SplitToningBalance="0"
   crs:GrainAmount="12"
   crs:GrainSize="24"
   crs:GrainFrequency="50"
   crs:PostCropVignetteAmount="-14"
   crs:ConvertToGrayscale="False">
   <crs:Name><rdf:Alt><rdf:li xml:lang="x-default">Light Leak Daylight - Soft Amber Haze</rdf:li></rdf:Alt></crs:Name>
   <crs:ToneCurvePV2012>
    <rdf:Seq>
     <rdf:li>0, 8</rdf:li>
     <rdf:li>48, 43</rdf:li>
     <rdf:li>128, 132</rdf:li>
     <rdf:li>192, 190</rdf:li>
     <rdf:li>255, 244</rdf:li>
    </rdf:Seq>
   </crs:ToneCurvePV2012>
   <crs:ToneCurvePV2012Red><rdf:Seq><rdf:li>0, 0</rdf:li><rdf:li>255, 255</rdf:li></rdf:Seq></crs:ToneCurvePV2012Red>
   <crs:ToneCurvePV2012Green><rdf:Seq><rdf:li>0, 0</rdf:li><rdf:li>255, 255</rdf:li></rdf:Seq></crs:ToneCurvePV2012Green>
   <crs:ToneCurvePV2012Blue><rdf:Seq><rdf:li>0, 0</rdf:li><rdf:li>255, 255</rdf:li></rdf:Seq></crs:ToneCurvePV2012Blue>
   <crs:MaskGroupBasedCorrections>
    <rdf:Seq>
     <rdf:li>
      <rdf:Description
       crs:What="Correction"
       crs:CorrectionAmount="1"
       crs:CorrectionActive="true"
       crs:CorrectionName="Amber Haze Hot Spot"
       crs:LocalToningHue="38.000"
       crs:LocalToningSaturation="0.450"
       crs:LocalExposure2012="0.300"
       crs:LocalTemperature="0.700"
       crs:LocalTint="0.200">
      <crs:CorrectionMasks>
       <rdf:Seq>
       <rdf:li
         crs:What="Mask/CircularGradient"
         crs:MaskActive="true"
         crs:MaskInverted="false"
         crs:MaskValue="1"
         crs:Top="-0.150"
         crs:Left="-0.050"
         crs:Bottom="0.300"
         crs:Right="0.550"
         crs:Angle="10.000"
         crs:Midpoint="50"
         crs:Roundness="0"
         crs:Feather="90.000"/>
       </rdf:Seq>
      </crs:CorrectionMasks>
      </rdf:Description>
     </rdf:li>
     <rdf:li>
      <rdf:Description
       crs:What="Correction"
       crs:CorrectionAmount="1"
       crs:CorrectionActive="true"
       crs:CorrectionName="Amber Haze Wash"
       crs:LocalToningHue="38.000"
       crs:LocalToningSaturation="0.350"
       crs:LocalExposure2012="0.200"
       crs:LocalTemperature="0.650"
       crs:LocalTint="0.200">
      <crs:CorrectionMasks>
       <rdf:Seq>
       <rdf:li
         crs:What="Mask/Gradient"
         crs:MaskActive="true"
         crs:MaskInverted="false"
         crs:MaskValue="1"
         crs:ZeroX="0.500"
         crs:ZeroY="0.850"
         crs:FullX="0.450"
         crs:FullY="0.000"/>
       </rdf:Seq>
      </crs:CorrectionMasks>
      </rdf:Description>
     </rdf:li>
    </rdf:Seq>
   </crs:MaskGroupBasedCorrections>
  </rdf:Description>
 </rdf:RDF>
</x:xmpmeta>
"""

    const val SUN_FLARE_XMP: String = """
<x:xmpmeta xmlns:x="adobe:ns:meta/">
 <rdf:RDF xmlns:rdf="http://www.w3.org/1999/02/22-rdf-syntax-ns#">
  <rdf:Description rdf:about=""
    xmlns:crs="http://ns.adobe.com/camera-raw-settings/1.0/"
   crs:WhiteBalance="Custom"
   crs:IncrementalTemperature="+5"
   crs:IncrementalTint="+2"
   crs:Exposure2012="+0.08"
   crs:Contrast2012="-16"
   crs:Highlights2012="-42"
   crs:Shadows2012="+26"
   crs:Whites2012="-16"
   crs:Blacks2012="+14"
   crs:Texture="-10"
   crs:Clarity2012="-12"
   crs:Dehaze="0"
   crs:Vibrance="-2"
   crs:Saturation="-2"
   crs:Sharpness="0"
   crs:HueAdjustmentRed="0"
   crs:HueAdjustmentOrange="0"
   crs:HueAdjustmentYellow="-4"
   crs:HueAdjustmentGreen="-6"
   crs:HueAdjustmentAqua="+2"
   crs:HueAdjustmentBlue="-6"
   crs:HueAdjustmentPurple="0"
   crs:HueAdjustmentMagenta="0"
   crs:SaturationAdjustmentRed="+8"
   crs:SaturationAdjustmentOrange="+4"
   crs:SaturationAdjustmentYellow="-10"
   crs:SaturationAdjustmentGreen="-14"
   crs:SaturationAdjustmentAqua="-4"
   crs:SaturationAdjustmentBlue="-6"
   crs:SaturationAdjustmentPurple="-6"
   crs:SaturationAdjustmentMagenta="-4"
   crs:LuminanceAdjustmentRed="+2"
   crs:LuminanceAdjustmentOrange="+4"
   crs:LuminanceAdjustmentYellow="+2"
   crs:LuminanceAdjustmentGreen="-2"
   crs:LuminanceAdjustmentAqua="-4"
   crs:LuminanceAdjustmentBlue="-4"
   crs:LuminanceAdjustmentPurple="0"
   crs:LuminanceAdjustmentMagenta="0"
   crs:SplitToningShadowHue="200"
   crs:SplitToningShadowSaturation="6"
   crs:SplitToningHighlightHue="45"
   crs:SplitToningHighlightSaturation="8"
   crs:SplitToningBalance="0"
   crs:GrainAmount="12"
   crs:GrainSize="24"
   crs:GrainFrequency="50"
   crs:PostCropVignetteAmount="-14"
   crs:ConvertToGrayscale="False">
   <crs:Name><rdf:Alt><rdf:li xml:lang="x-default">Light Leak Daylight - Sun Flare</rdf:li></rdf:Alt></crs:Name>
   <crs:ToneCurvePV2012>
    <rdf:Seq>
     <rdf:li>0, 8</rdf:li>
     <rdf:li>48, 43</rdf:li>
     <rdf:li>128, 132</rdf:li>
     <rdf:li>192, 190</rdf:li>
     <rdf:li>255, 244</rdf:li>
    </rdf:Seq>
   </crs:ToneCurvePV2012>
   <crs:ToneCurvePV2012Red><rdf:Seq><rdf:li>0, 0</rdf:li><rdf:li>255, 255</rdf:li></rdf:Seq></crs:ToneCurvePV2012Red>
   <crs:ToneCurvePV2012Green><rdf:Seq><rdf:li>0, 0</rdf:li><rdf:li>255, 255</rdf:li></rdf:Seq></crs:ToneCurvePV2012Green>
   <crs:ToneCurvePV2012Blue><rdf:Seq><rdf:li>0, 0</rdf:li><rdf:li>255, 255</rdf:li></rdf:Seq></crs:ToneCurvePV2012Blue>
   <crs:MaskGroupBasedCorrections>
    <rdf:Seq>
     <rdf:li>
      <rdf:Description
       crs:What="Correction"
       crs:CorrectionAmount="1"
       crs:CorrectionActive="true"
       crs:CorrectionName="Sun Flare Hot Spot"
       crs:LocalToningHue="26.000"
       crs:LocalToningSaturation="0.600"
       crs:LocalExposure2012="0.420"
       crs:LocalTemperature="0.850"
       crs:LocalTint="0.000">
      <crs:CorrectionMasks>
       <rdf:Seq>
       <rdf:li
         crs:What="Mask/CircularGradient"
         crs:MaskActive="true"
         crs:MaskInverted="false"
         crs:MaskValue="1"
         crs:Top="-0.100"
         crs:Left="-0.100"
         crs:Bottom="0.360"
         crs:Right="0.420"
         crs:Angle="35.000"
         crs:Midpoint="50"
         crs:Roundness="0"
         crs:Feather="85.000"/>
       </rdf:Seq>
      </crs:CorrectionMasks>
      </rdf:Description>
     </rdf:li>
     <rdf:li>
      <rdf:Description
       crs:What="Correction"
       crs:CorrectionAmount="1"
       crs:CorrectionActive="true"
       crs:CorrectionName="Sun Flare Wash"
       crs:LocalToningHue="30.000"
       crs:LocalToningSaturation="0.300"
       crs:LocalExposure2012="0.180"
       crs:LocalTemperature="0.700"
       crs:LocalTint="0.200">
      <crs:CorrectionMasks>
       <rdf:Seq>
       <rdf:li
         crs:What="Mask/Gradient"
         crs:MaskActive="true"
         crs:MaskInverted="false"
         crs:MaskValue="1"
         crs:ZeroX="0.550"
         crs:ZeroY="0.500"
         crs:FullX="0.000"
         crs:FullY="0.000"/>
       </rdf:Seq>
      </crs:CorrectionMasks>
      </rdf:Description>
     </rdf:li>
    </rdf:Seq>
   </crs:MaskGroupBasedCorrections>
  </rdf:Description>
 </rdf:RDF>
</x:xmpmeta>
"""

    const val GOLDEN_EDGE_XMP: String = """
<x:xmpmeta xmlns:x="adobe:ns:meta/">
 <rdf:RDF xmlns:rdf="http://www.w3.org/1999/02/22-rdf-syntax-ns#">
  <rdf:Description rdf:about=""
    xmlns:crs="http://ns.adobe.com/camera-raw-settings/1.0/"
   crs:WhiteBalance="Custom"
   crs:IncrementalTemperature="+5"
   crs:IncrementalTint="+2"
   crs:Exposure2012="+0.08"
   crs:Contrast2012="-16"
   crs:Highlights2012="-42"
   crs:Shadows2012="+26"
   crs:Whites2012="-16"
   crs:Blacks2012="+14"
   crs:Texture="-10"
   crs:Clarity2012="-12"
   crs:Dehaze="0"
   crs:Vibrance="-2"
   crs:Saturation="-2"
   crs:Sharpness="0"
   crs:HueAdjustmentRed="0"
   crs:HueAdjustmentOrange="0"
   crs:HueAdjustmentYellow="-4"
   crs:HueAdjustmentGreen="-6"
   crs:HueAdjustmentAqua="+2"
   crs:HueAdjustmentBlue="-6"
   crs:HueAdjustmentPurple="0"
   crs:HueAdjustmentMagenta="0"
   crs:SaturationAdjustmentRed="+8"
   crs:SaturationAdjustmentOrange="+4"
   crs:SaturationAdjustmentYellow="-10"
   crs:SaturationAdjustmentGreen="-14"
   crs:SaturationAdjustmentAqua="-4"
   crs:SaturationAdjustmentBlue="-6"
   crs:SaturationAdjustmentPurple="-6"
   crs:SaturationAdjustmentMagenta="-4"
   crs:LuminanceAdjustmentRed="+2"
   crs:LuminanceAdjustmentOrange="+4"
   crs:LuminanceAdjustmentYellow="+2"
   crs:LuminanceAdjustmentGreen="-2"
   crs:LuminanceAdjustmentAqua="-4"
   crs:LuminanceAdjustmentBlue="-4"
   crs:LuminanceAdjustmentPurple="0"
   crs:LuminanceAdjustmentMagenta="0"
   crs:SplitToningShadowHue="200"
   crs:SplitToningShadowSaturation="6"
   crs:SplitToningHighlightHue="45"
   crs:SplitToningHighlightSaturation="8"
   crs:SplitToningBalance="0"
   crs:GrainAmount="12"
   crs:GrainSize="24"
   crs:GrainFrequency="50"
   crs:PostCropVignetteAmount="-14"
   crs:ConvertToGrayscale="False">
   <crs:Name><rdf:Alt><rdf:li xml:lang="x-default">Light Leak Daylight - Golden Edge</rdf:li></rdf:Alt></crs:Name>
   <crs:ToneCurvePV2012>
    <rdf:Seq>
     <rdf:li>0, 8</rdf:li>
     <rdf:li>48, 43</rdf:li>
     <rdf:li>128, 132</rdf:li>
     <rdf:li>192, 190</rdf:li>
     <rdf:li>255, 244</rdf:li>
    </rdf:Seq>
   </crs:ToneCurvePV2012>
   <crs:ToneCurvePV2012Red><rdf:Seq><rdf:li>0, 0</rdf:li><rdf:li>255, 255</rdf:li></rdf:Seq></crs:ToneCurvePV2012Red>
   <crs:ToneCurvePV2012Green><rdf:Seq><rdf:li>0, 0</rdf:li><rdf:li>255, 255</rdf:li></rdf:Seq></crs:ToneCurvePV2012Green>
   <crs:ToneCurvePV2012Blue><rdf:Seq><rdf:li>0, 0</rdf:li><rdf:li>255, 255</rdf:li></rdf:Seq></crs:ToneCurvePV2012Blue>
   <crs:MaskGroupBasedCorrections>
    <rdf:Seq>
     <rdf:li>
      <rdf:Description
       crs:What="Correction"
       crs:CorrectionAmount="1"
       crs:CorrectionActive="true"
       crs:CorrectionName="Golden Edge Hot Spot"
       crs:LocalToningHue="46.000"
       crs:LocalToningSaturation="0.600"
       crs:LocalExposure2012="0.400"
       crs:LocalTemperature="0.850"
       crs:LocalTint="0.000">
      <crs:CorrectionMasks>
       <rdf:Seq>
       <rdf:li
         crs:What="Mask/CircularGradient"
         crs:MaskActive="true"
         crs:MaskInverted="false"
         crs:MaskValue="1"
         crs:Top="0.020"
         crs:Left="0.620"
         crs:Bottom="0.500"
         crs:Right="1.120"
         crs:Angle="-25.000"
         crs:Midpoint="50"
         crs:Roundness="0"
         crs:Feather="85.000"/>
       </rdf:Seq>
      </crs:CorrectionMasks>
      </rdf:Description>
     </rdf:li>
     <rdf:li>
      <rdf:Description
       crs:What="Correction"
       crs:CorrectionAmount="1"
       crs:CorrectionActive="true"
       crs:CorrectionName="Golden Edge Wash"
       crs:LocalToningHue="45.000"
       crs:LocalToningSaturation="0.320"
       crs:LocalExposure2012="0.180"
       crs:LocalTemperature="0.800"
       crs:LocalTint="0.100">
      <crs:CorrectionMasks>
       <rdf:Seq>
       <rdf:li
         crs:What="Mask/Gradient"
         crs:MaskActive="true"
         crs:MaskInverted="false"
         crs:MaskValue="1"
         crs:ZeroX="0.380"
         crs:ZeroY="0.300"
         crs:FullX="1.000"
         crs:FullY="0.150"/>
       </rdf:Seq>
      </crs:CorrectionMasks>
      </rdf:Description>
     </rdf:li>
    </rdf:Seq>
   </crs:MaskGroupBasedCorrections>
  </rdf:Description>
 </rdf:RDF>
</x:xmpmeta>
"""

    const val AMBER_TORCH_XMP: String = """
<x:xmpmeta xmlns:x="adobe:ns:meta/">
 <rdf:RDF xmlns:rdf="http://www.w3.org/1999/02/22-rdf-syntax-ns#">
  <rdf:Description rdf:about=""
    xmlns:crs="http://ns.adobe.com/camera-raw-settings/1.0/"
   crs:WhiteBalance="Custom"
   crs:IncrementalTemperature="-3"
   crs:IncrementalTint="+2"
   crs:Exposure2012="+0.05"
   crs:Contrast2012="-10"
   crs:Highlights2012="-38"
   crs:Shadows2012="+22"
   crs:Whites2012="-14"
   crs:Blacks2012="+14"
   crs:Texture="-10"
   crs:Clarity2012="-10"
   crs:Dehaze="0"
   crs:Vibrance="-2"
   crs:Saturation="-2"
   crs:Sharpness="0"
   crs:HueAdjustmentRed="0"
   crs:HueAdjustmentOrange="-2"
   crs:HueAdjustmentYellow="-6"
   crs:HueAdjustmentGreen="-6"
   crs:HueAdjustmentAqua="+2"
   crs:HueAdjustmentBlue="-4"
   crs:HueAdjustmentPurple="0"
   crs:HueAdjustmentMagenta="0"
   crs:SaturationAdjustmentRed="+4"
   crs:SaturationAdjustmentOrange="0"
   crs:SaturationAdjustmentYellow="-14"
   crs:SaturationAdjustmentGreen="-16"
   crs:SaturationAdjustmentAqua="-2"
   crs:SaturationAdjustmentBlue="0"
   crs:SaturationAdjustmentPurple="-4"
   crs:SaturationAdjustmentMagenta="-4"
   crs:LuminanceAdjustmentRed="0"
   crs:LuminanceAdjustmentOrange="+2"
   crs:LuminanceAdjustmentYellow="0"
   crs:LuminanceAdjustmentGreen="-4"
   crs:LuminanceAdjustmentAqua="-6"
   crs:LuminanceAdjustmentBlue="-8"
   crs:LuminanceAdjustmentPurple="0"
   crs:LuminanceAdjustmentMagenta="0"
   crs:SplitToningShadowHue="215"
   crs:SplitToningShadowSaturation="10"
   crs:SplitToningHighlightHue="195"
   crs:SplitToningHighlightSaturation="4"
   crs:SplitToningBalance="-4"
   crs:GrainAmount="16"
   crs:GrainSize="24"
   crs:GrainFrequency="50"
   crs:PostCropVignetteAmount="-16"
   crs:ConvertToGrayscale="False">
   <crs:Name><rdf:Alt><rdf:li xml:lang="x-default">Light Leak Night - Amber Torch</rdf:li></rdf:Alt></crs:Name>
   <crs:ToneCurvePV2012>
    <rdf:Seq>
     <rdf:li>0, 10</rdf:li>
     <rdf:li>48, 48</rdf:li>
     <rdf:li>128, 130</rdf:li>
     <rdf:li>192, 194</rdf:li>
     <rdf:li>255, 246</rdf:li>
    </rdf:Seq>
   </crs:ToneCurvePV2012>
   <crs:ToneCurvePV2012Red><rdf:Seq><rdf:li>0, 0</rdf:li><rdf:li>255, 255</rdf:li></rdf:Seq></crs:ToneCurvePV2012Red>
   <crs:ToneCurvePV2012Green><rdf:Seq><rdf:li>0, 0</rdf:li><rdf:li>255, 255</rdf:li></rdf:Seq></crs:ToneCurvePV2012Green>
   <crs:ToneCurvePV2012Blue><rdf:Seq><rdf:li>0, 0</rdf:li><rdf:li>255, 255</rdf:li></rdf:Seq></crs:ToneCurvePV2012Blue>
   <crs:MaskGroupBasedCorrections>
    <rdf:Seq>
     <rdf:li>
      <rdf:Description
       crs:What="Correction"
       crs:CorrectionAmount="1"
       crs:CorrectionActive="true"
       crs:CorrectionName="Amber Torch Hot Spot"
       crs:LocalToningHue="34.000"
       crs:LocalToningSaturation="0.650"
       crs:LocalExposure2012="0.500"
       crs:LocalTemperature="0.850"
       crs:LocalTint="0.150">
      <crs:CorrectionMasks>
       <rdf:Seq>
       <rdf:li
         crs:What="Mask/CircularGradient"
         crs:MaskActive="true"
         crs:MaskInverted="false"
         crs:MaskValue="1"
         crs:Top="0.300"
         crs:Left="-0.150"
         crs:Bottom="0.780"
         crs:Right="0.380"
         crs:Angle="15.000"
         crs:Midpoint="50"
         crs:Roundness="0"
         crs:Feather="85.000"/>
       </rdf:Seq>
      </crs:CorrectionMasks>
      </rdf:Description>
     </rdf:li>
     <rdf:li>
      <rdf:Description
       crs:What="Correction"
       crs:CorrectionAmount="1"
       crs:CorrectionActive="true"
       crs:CorrectionName="Amber Torch Wash"
       crs:LocalToningHue="35.000"
       crs:LocalToningSaturation="0.380"
       crs:LocalExposure2012="0.180"
       crs:LocalTemperature="0.800"
       crs:LocalTint="0.100">
      <crs:CorrectionMasks>
       <rdf:Seq>
       <rdf:li
         crs:What="Mask/Gradient"
         crs:MaskActive="true"
         crs:MaskInverted="false"
         crs:MaskValue="1"
         crs:ZeroX="0.600"
         crs:ZeroY="0.480"
         crs:FullX="0.000"
         crs:FullY="0.500"/>
       </rdf:Seq>
      </crs:CorrectionMasks>
      </rdf:Description>
     </rdf:li>
    </rdf:Seq>
   </crs:MaskGroupBasedCorrections>
  </rdf:Description>
 </rdf:RDF>
</x:xmpmeta>
"""

    /**
     * Soft Amber Haze: parsed directly from XMP with gradient placement adapted for the broad,
     * feathered right-side amber haze visible in Reference Image 1 while retaining all XMP
     * toning, exposure, temperature, tint, and feather values verbatim.
     */
    val softAmberHazeGrading: ColorGradingParams by lazy {
        val parsed = XmpPresetParser.parseToGradingParams(SOFT_AMBER_HAZE_XMP)
        parsed.copy(
            radialLeak = parsed.radialLeak.copy(
                top = -0.06f,
                left = 0.50f,
                bottom = 0.70f,
                right = 1.18f,
                angleDegrees = -12f
            ),
            linearLeak = parsed.linearLeak.copy(
                zeroX = 0.24f,
                zeroY = 0.65f,
                fullX = 1.00f,
                fullY = 0.30f
            )
        )
    }

    /**
     * Sun Flare: parsed directly from XMP and horizontally mirrored from upper-left to upper-right
     * to match Reference Image 2 while preserving all grading and local optical parameters.
     */
    val sunFlareGrading: ColorGradingParams by lazy {
        XmpPresetParser.parseToGradingParams(SUN_FLARE_XMP).mirrorLightLeaksHorizontally()
    }

    /**
     * Golden Edge: parsed directly from XMP with its original right-edge mask geometry intact.
     */
    val goldenEdgeGrading: ColorGradingParams by lazy {
        XmpPresetParser.parseToGradingParams(GOLDEN_EDGE_XMP)
    }

    /**
     * Amber Torch: parsed directly from XMP and horizontally mirrored from left-edge to right-edge
     * to match the nighttime reference while preserving all cool-night grading & torch optics.
     */
    val amberTorchGrading: ColorGradingParams by lazy {
        XmpPresetParser.parseToGradingParams(AMBER_TORCH_XMP).mirrorLightLeaksHorizontally()
    }
}
